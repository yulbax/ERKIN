package io.github.yulbax.erkin.cli.tui

enum class Align { START, END }

sealed interface ColumnWidth {
    class Content(val max: Int = Int.MAX_VALUE) : ColumnWidth
    class Fixed(val cells: Int) : ColumnWidth
    data object Rest : ColumnWidth
}

class Column(val width: ColumnWidth = ColumnWidth.Content(), val align: Align = Align.START, val gap: Int = COLUMN_GAP)

class Span(val text: String, vararg val looks: Look)

class Cell(val spans: List<Span>, val span: Int = 1, val trailing: List<Span> = emptyList()) {
    constructor(text: String, vararg looks: Look) : this(listOf(Span(text, *looks)))

    val text: String
        get() = listOf(spans, trailing).map { part -> part.joinToString("") { it.text } }.filter { it.isNotBlank() }.joinToString(CUT_SEPARATOR)

    companion object {
        val EMPTY = Cell(emptyList())
    }
}

sealed interface TableItem {
    val key: String?

    class Row(
        override val key: String,
        val cells: List<Cell>,
        val onActivate: () -> Unit = {},
        val onInput: ((TuiInput) -> Boolean)? = null,
        val details: (() -> String?)? = null,
        val keys: (() -> Keys)? = null
    ) : TableItem

    class Header(val title: String) : TableItem {
        override val key: String? get() = null
    }
}

fun TuiFrame.table(key: String, columns: List<Column>, items: List<TableItem>, vararg looks: Look, width: Int = size.columns - ROW_PADDING) {
    val placed = items.filterIsInstance<TableItem.Row>().associateWith { place(it.cells, columns.size) }
    val widths = columnWidths(columns, placed.values, width)
    if (placed.keys.any { it.details != null }) describeRows()
    list(key, items.size, *looks, itemKey = { items[it].key }) { index ->
        when (val item = items[index]) {
            is TableItem.Header -> sectionHeader(item.title)
            is TableItem.Row -> {
                val cells = placed.getValue(item)
                val details = { item.details?.invoke() ?: cut(cells, columns, widths).takeIf { it.isNotEmpty() }?.joinToString(CUT_SEPARATOR) }
                val keys = item.keys
                if (keys == null) cursorRow(item.key, item.onActivate, item.onInput, details) { draw(columns, widths, cells) }
                else keyRow(item.key, keys, details) { draw(columns, widths, cells) }
            }
        }
    }
}

fun TuiFrame.spans(spans: List<Span>) = spans.filter { it.text.isNotEmpty() }.forEach { text(it.text, *it.looks) }

fun TuiFrame.textWidth(text: String): Int = if (text.all(::isNarrow)) text.length else measure.width(text)

private class Placed(val column: Int, val cell: Cell, val width: Int, val trailingWidth: Int) {
    val needed: Int get() = if (trailingWidth == 0) width else width + TRAILING_GAP + trailingWidth
}

private fun TuiFrame.place(cells: List<Cell>, count: Int): List<Placed> {
    var column = 0
    return cells.mapNotNull { cell ->
        val start = column
        column += cell.span.coerceAtLeast(1)
        if (start < count) Placed(start, cell, spansWidth(cell.spans), spansWidth(cell.trailing)) else null
    }
}

private fun TuiFrame.spansWidth(spans: List<Span>): Int = spans.sumOf { textWidth(it.text) }

private fun covered(placed: Placed, columns: List<Column>, widths: List<Int>): List<Int> =
    (placed.column until minOf(columns.size, placed.column + placed.cell.span.coerceAtLeast(1))).filter { widths[it] > 0 }

private fun room(shown: List<Int>, columns: List<Column>, widths: List<Int>): Int =
    shown.sumOf { widths[it] } + shown.drop(1).sumOf { columns[it].gap }

private fun cut(cells: List<Placed>, columns: List<Column>, widths: List<Int>): List<String> =
    cells.filter { it.needed > room(covered(it, columns, widths), columns, widths) }.map { it.cell.text }

private fun TuiFrame.draw(columns: List<Column>, widths: List<Int>, cells: List<Placed>) {
    val byColumn = cells.associateBy { it.column }
    var column = 0
    var first = true
    while (column < columns.size) {
        val placed = byColumn[column]
        val span = placed?.cell?.span?.coerceAtLeast(1) ?: 1
        val shown = (column until minOf(columns.size, column + span)).filter { widths[it] > 0 }
        column += span
        if (shown.isEmpty()) continue
        val gap = columns[shown.first()].gap
        if (!first && gap > 0) text(" ".repeat(gap))
        first = false
        drawCell(placed, room(shown, columns, widths), columns[shown.last()].align)
    }
}

private fun TuiFrame.drawCell(placed: Placed?, room: Int, align: Align) {
    if (placed == null) {
        pad(room)
        return
    }
    val (tail, tailWidth) = fit(placed.cell.trailing, placed.trailingWidth, room - placed.width - TRAILING_GAP)
    val (head, headWidth) = fit(placed.cell.spans, placed.width, room - if (tailWidth > 0) tailWidth + TRAILING_GAP else 0)
    val free = room - headWidth - tailWidth
    if (tail.isNotEmpty()) {
        spans(head)
        pad(free)
        spans(tail)
        return
    }
    if (align == Align.END) pad(free)
    spans(head)
    if (align == Align.START) pad(free)
}

private fun TuiFrame.pad(cells: Int) {
    if (cells > 0) text(" ".repeat(cells))
}

private fun TuiFrame.fit(spans: List<Span>, width: Int, room: Int): Pair<List<Span>, Int> {
    if (width <= room) return spans to width
    if (room < 1) return emptyList<Span>() to 0
    var left = room - textWidth(ELLIPSIS)
    val kept = mutableListOf<Span>()
    for (span in spans) {
        val spanWidth = textWidth(span.text)
        if (spanWidth <= left) {
            kept += span
            left -= spanWidth
            continue
        }
        kept += Span(prefixWithin(span.text, left) + ELLIPSIS, *span.looks)
        break
    }
    return kept to spansWidth(kept)
}

internal fun TuiFrame.prefixWithin(text: String, room: Int): String {
    var low = 0
    var high = text.length
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (textWidth(text.take(boundary(text, middle))) <= room) low = middle else high = middle - 1
    }
    return text.take(boundary(text, low))
}

private fun boundary(text: String, index: Int): Int = if (index in 1 until text.length && text[index - 1].isHighSurrogate()) index - 1 else index

private fun isNarrow(char: Char): Boolean =
    char in ' '..'~' || char in ' '..'ɏ' || char in 'Ѐ'..'ӿ' || char in '‐'..'‧' ||
        char in '‰'..'⁞' || char in '←'..'⇿' || char in '─'..'◿'

private fun columnWidths(columns: List<Column>, rows: Collection<List<Placed>>, available: Int): List<Int> {
    val widths = columns.mapIndexed { index, column ->
        when (val width = column.width) {
            is ColumnWidth.Content -> minOf(width.max, rows.maxOfOrNull { row -> row.firstOrNull { it.column == index && it.cell.span <= 1 }?.needed ?: 0 } ?: 0)
            is ColumnWidth.Fixed -> width.cells
            ColumnWidth.Rest -> REST_MIN
        }
    }.toMutableList()
    fun total(): Int {
        val shown = widths.withIndex().filter { it.value > 0 }
        return shown.sumOf { it.value } + shown.drop(1).sumOf { columns[it.index].gap }
    }
    var excess = total() - available
    while (excess > 0) {
        val widest = widths.indices.filter { columns[it].width is ColumnWidth.Content && widths[it] > CONTENT_MIN }.maxByOrNull { widths[it] } ?: break
        val cut = minOf(excess, widths[widest] - CONTENT_MIN)
        widths[widest] -= cut
        excess -= cut
    }
    val rest = columns.indexOfFirst { it.width == ColumnWidth.Rest }
    if (rest >= 0) widths[rest] += (available - total()).coerceAtLeast(0)
    return widths
}

private const val COLUMN_GAP = 2
private const val TRAILING_GAP = 2
private const val ROW_PADDING = 2
private const val REST_MIN = 1
private const val CONTENT_MIN = 4
private const val ELLIPSIS = "…"
private const val CUT_SEPARATOR = " · "
