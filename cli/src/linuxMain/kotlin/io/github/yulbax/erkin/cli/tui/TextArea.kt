package io.github.yulbax.erkin.cli.tui

private class VisualRow(val start: Int, val end: Int, val continues: Boolean) {
    val last: Int get() = if (continues) end - 1 else end
}

private class TextLayout(value: String, requestedWidth: Int) {
    private val width = requestedWidth.coerceAtLeast(1)

    val rows: List<VisualRow> = buildList {
        var lineStart = 0
        while (true) {
            val lineEnd = value.indexOf('\n', lineStart).let { if (it < 0) value.length else it }
            var start = lineStart
            while (lineEnd - start >= width) {
                add(VisualRow(start, start + width, continues = true))
                start += width
            }
            add(VisualRow(start, lineEnd, continues = false))
            if (lineEnd >= value.length) break
            lineStart = lineEnd + 1
        }
    }

    fun rowOf(cursor: Int): Int = rows.indexOfLast { it.start <= cursor }.coerceAtLeast(0)

    fun above(cursor: Int, row: Int): Int = within(rows[row - 1], cursor - rows[row].start)

    fun below(cursor: Int, row: Int): Int = within(rows[row + 1], cursor - rows[row].start)

    private fun within(target: VisualRow, column: Int) = (target.start + column).coerceAtMost(target.last)
}

fun TuiFrame.fieldWidth(dialogWidth: Int): Int = dialogWidth.coerceAtMost(size.columns - FRAME_MARGIN) - FIELD_CHROME

fun TuiFrame.textArea(
    key: String,
    value: String,
    onValueChange: (String) -> Unit,
    width: Int,
    rows: Int,
    label: String? = null,
    placeholder: String = "",
    multiline: Boolean = true,
    onSubmit: () -> Unit = {}
) {
    val theme = Theme.current
    val focused = isFocused(key)
    val layout = TextLayout(value, width)
    val cursor = cursorOf(key, value.length)
    val cursorRow = layout.rowOf(cursor)
    val topKey = "$key#top"
    val top = cursorOf(topKey, layout.rows.size)
        .coerceIn((cursorRow - rows + 1).coerceAtLeast(0), cursorRow)
        .coerceAtMost((layout.rows.size - rows).coerceAtLeast(0))
    moveCursor(topKey, top)
    val edit: (TuiInput) -> Boolean = { input ->
        val at = cursorOf(key, value.length)
        val row = layout.rowOf(at)
        fun insert(text: String) {
            onValueChange(value.substring(0, at) + text + value.substring(at))
            moveCursor(key, at + text.length)
        }
        when (input) {
            is TuiInput.Typed -> {
                val text = input.text.replace("\r\n", "\n").replace('\r', '\n')
                insert(if (multiline) text else text.replace("\n", ""))
                true
            }
            is TuiInput.Key -> when (input.key) {
                TuiKey.ENTER -> multiline.also { if (it) insert("\n") }
                TuiKey.BACKSPACE -> {
                    if (at > 0) {
                        onValueChange(value.removeRange(at - 1, at))
                        moveCursor(key, at - 1)
                    }
                    true
                }
                TuiKey.DELETE -> {
                    if (at < value.length) onValueChange(value.removeRange(at, at + 1))
                    true
                }
                TuiKey.LEFT -> { moveCursor(key, (at - 1).coerceAtLeast(0)); true }
                TuiKey.RIGHT -> { moveCursor(key, (at + 1).coerceAtMost(value.length)); true }
                TuiKey.HOME -> { moveCursor(key, layout.rows[row].start); true }
                TuiKey.END -> { moveCursor(key, layout.rows[row].last); true }
                TuiKey.UP -> (row > 0).also { if (it) moveCursor(key, layout.above(at, row)) }
                TuiKey.DOWN -> (row < layout.rows.lastIndex).also { if (it) moveCursor(key, layout.below(at, row)) }
                else -> false
            }
        }
    }
    column(*focusLooks(focused), Look.Focusable(key, onInput = edit, onActivate = onSubmit)) {
        if (label != null) {
            row {
                text(" ")
                text(label, Look.Foreground(if (focused) theme.primary else theme.onSurfaceVariant))
                filler()
            }
        }
        repeat(rows) { offset ->
            val index = top + offset
            val visual = layout.rows.getOrNull(index)
            row {
                text(" ")
                when {
                    visual == null -> Unit
                    value.isEmpty() && !focused -> text(placeholder, Look.Foreground(theme.onSurfaceVariant))
                    focused && index == cursorRow -> {
                        text(value.substring(visual.start, cursor))
                        text(value.getOrNull(cursor)?.takeIf { it != '\n' }?.toString() ?: " ", Look.Inverted)
                        if (cursor + 1 < visual.end) text(value.substring(cursor + 1, visual.end))
                    }
                    else -> text(value.substring(visual.start, visual.end))
                }
                filler()
                text(" ")
            }
        }
    }
}

private const val FRAME_MARGIN = 2
private const val FIELD_CHROME = 10
