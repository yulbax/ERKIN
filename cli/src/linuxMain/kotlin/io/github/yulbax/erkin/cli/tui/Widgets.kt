package io.github.yulbax.erkin.cli.tui

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr

object Glyph {
    const val BACK = "←"
    const val SEARCH = "⌕"
    const val ADD = "+"
    const val REFRESH = "⟳"
    const val PING = "⚡"
    const val TOGGLE_OPEN = "["
    const val TOGGLE_CLOSE = "]"
    const val TOGGLE_ON = "x"
    const val TOGGLE_OFF = " "
    const val CHEVRON = "›"
    const val STEP_BACK = "‹"
    const val STEP_FORWARD = "›"
    const val DOT = "●"
    const val FOLDER = "▸"
    const val CURSOR = "▏"
    const val EXPANDED = "▾"
    const val WARNING = "⚠"
}

enum class ButtonKind { FILLED, TONAL, OUTLINED, TEXT }

enum class BranchMark {
    PLAIN,
    PATH,
    SELECTED;

    companion object {
        fun of(index: Int, selectedAt: Int): BranchMark = when {
            selectedAt < 0 || index > selectedAt -> PLAIN
            index == selectedAt -> SELECTED
            else -> PATH
        }
    }
}

private val theme get() = Theme.current

fun TuiFrame.button(key: String, label: String, kind: ButtonKind = ButtonKind.TEXT, enabled: Boolean = true, onClick: () -> Unit) {
    if (!enabled) {
        text(" $label ", Look.Foreground(theme.outline))
        return
    }
    val looks = when {
        isFocused(key) -> arrayOf(Look.Background(theme.primary), Look.Foreground(theme.onPrimary), Look.Bold)
        kind == ButtonKind.FILLED -> arrayOf(Look.Background(theme.primaryContainer), Look.Foreground(theme.onPrimaryContainer), Look.Bold)
        kind == ButtonKind.TONAL -> arrayOf(Look.Background(theme.secondaryContainer), Look.Foreground(theme.onSecondaryContainer))
        else -> arrayOf(Look.Foreground(theme.primary), Look.Bold)
    }
    text(" $label ", *looks, Look.Focusable(key, onActivate = onClick))
}

fun TuiFrame.textField(
    key: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    label: String? = null,
    masked: Boolean = false,
    leading: String? = null,
    onSubmit: () -> Unit = {}
) = formRow(key, label, onActivate = onSubmit, onInput = lineEditor(key, value, onValueChange)) {
    leading?.let { text("$it ", Look.Foreground(theme.onSurfaceVariant)) }
    row(Look.Flex) { editedText(key, value, placeholder, masked, FIELD_VALUE_WIDTH) }
}

fun TuiFrame.formRow(
    key: String,
    label: String?,
    onActivate: () -> Unit = {},
    onInput: ((TuiInput) -> Boolean)? = null,
    content: TuiFrame.() -> Unit
) = cursorRow(key, onActivate, onInput) {
    label?.let { text(it.labelColumn(), Look.Foreground(if (isFocused(key)) theme.primary else theme.onSurfaceVariant)) }
    content()
}

fun TuiFrame.cycleField(key: String, label: String, value: String, color: UInt = theme.onSurface, onStep: (Int) -> Unit) =
    formRow(key, label, onActivate = { onStep(1) }, onInput = { input ->
        when ((input as? TuiInput.Key)?.key) {
            TuiKey.LEFT -> true.also { onStep(-1) }
            TuiKey.RIGHT -> true.also { onStep(1) }
            else -> false
        }
    }) {
        val focused = isFocused(key)
        if (focused) text("${Glyph.STEP_BACK} ", Look.Foreground(theme.primary))
        text(value, Look.Foreground(color))
        if (focused) text(" ${Glyph.STEP_FORWARD}", Look.Foreground(theme.primary))
    }

fun TuiFrame.pickField(key: String, label: String, value: String, onPick: () -> Unit) = formRow(key, label, onActivate = onPick) {
    text(value)
    filler()
    text(Glyph.CHEVRON, Look.Foreground(theme.onSurfaceVariant))
}

class PickerFilter(val query: String, private val onQueryChange: (String) -> Unit) {
    fun handles(input: TuiInput): Boolean = when {
        input is TuiInput.Typed && (input.text.isNotBlank() || query.isNotEmpty()) -> true.also { onQueryChange(query + input.text) }
        input is TuiInput.Key && input.key == TuiKey.BACKSPACE && query.isNotEmpty() -> true.also { onQueryChange(query.dropLast(1)) }
        else -> false
    }

    fun matches(vararg texts: String?): Boolean = query.isBlank() || texts.any { it?.contains(query.trim(), ignoreCase = true) == true }
}

fun TuiFrame.pickerDialog(
    scope: String,
    title: String,
    filter: PickerFilter,
    placeholder: String,
    onDismiss: () -> Unit,
    width: Int = DIALOG_WIDTH,
    confirm: Pair<String, () -> Unit>? = null,
    content: TuiFrame.() -> Unit
) = dialog(scope, title, onDismiss, confirm = confirm, width = width) {
    row(Look.Focusable("$scope.filter", initial = false, onInput = filter::handles, onActivate = {})) {
        text(" / ", Look.Foreground(theme.primary), Look.Bold)
        if (filter.query.isEmpty()) text(placeholder, Look.Foreground(theme.onSurfaceVariant)) else text(filter.query)
        text(Glyph.CURSOR, Look.Foreground(theme.primary))
        filler()
    }
    content()
}

fun pickerInput(filter: PickerFilter, onInput: ((TuiInput) -> Boolean)? = null): (TuiInput) -> Boolean =
    { input -> onInput?.invoke(input) == true || filter.handles(input) }

fun selectionSpans(selected: Boolean): List<Span> = listOf(Span(if (selected) "${Glyph.DOT} " else "  ", Look.Foreground(theme.primary)))

private fun String.labelColumn(): String = if (length >= FIELD_LABEL_WIDTH) take(FIELD_LABEL_WIDTH - 2) + "… " else padEnd(FIELD_LABEL_WIDTH)

fun TuiFrame.inputLine(key: String, value: String, onValueChange: (String) -> Unit, window: Int, masked: Boolean = false, onSubmit: () -> Unit) {
    row(Look.GrowWidth, Look.Focusable(key, onInput = lineEditor(key, value, onValueChange), onActivate = onSubmit)) {
        editedText(key, value, "", masked, window)
        filler()
    }
}

fun TuiFrame.keyRow(key: String, keys: () -> Keys, details: (() -> String?)? = null, content: TuiFrame.() -> Unit) {
    rowKeys(key, keys)
    cursorRow(key, { keys().pressEnter() }, { input -> keys().press(input) }, details, content)
}

fun TuiFrame.cursorRow(
    key: String,
    onActivate: () -> Unit = {},
    onInput: ((TuiInput) -> Boolean)? = null,
    details: (() -> String?)? = null,
    content: TuiFrame.() -> Unit
) {
    details?.let { rowDetails(key, it) }
    val looks = focusLooks(isFocused(key)) + Look.Focusable(key, onInput = onInput, onActivate = onActivate)
    row(*looks) {
        text(" ")
        row(Look.GrowWidth) { content() }
        text(" ")
    }
}

internal fun focusLooks(focused: Boolean): Array<Look> =
    if (focused) arrayOf(Look.Background(theme.secondaryContainer), Look.Foreground(theme.onSecondaryContainer)) else emptyArray()

private fun TuiFrame.editedText(key: String, value: String, placeholder: String, masked: Boolean, window: Int = Int.MAX_VALUE) {
    val shown = if (masked) "•".repeat(value.length) else value
    val cursor = cursorOf(key, value.length)
    when {
        value.isEmpty() && !isFocused(key) -> text(placeholder, Look.Foreground(theme.onSurfaceVariant))
        isFocused(key) -> {
            val start = if (shown.length < window) 0 else (cursor - window + 2).coerceAtLeast(0)
            val end = minOf(shown.length, start + window - 1)
            if (start > 0) text(ELLIPSIS, Look.Foreground(theme.onSurfaceVariant))
            val before = shown.substring(if (start > 0) start + 1 else start, cursor)
            if (before.isNotEmpty()) text(before)
            text(shown.getOrNull(cursor)?.toString() ?: " ", Look.Inverted)
            if (cursor + 1 < end) text(shown.substring(cursor + 1, end))
            if (end < shown.length) text(ELLIPSIS, Look.Foreground(theme.onSurfaceVariant))
        }
        shown.length > window -> text(shown.take(window - 1) + ELLIPSIS)
        else -> text(shown)
    }
}

private fun TuiFrame.lineEditor(key: String, value: String, onValueChange: (String) -> Unit): (TuiInput) -> Boolean = { input ->
    val at = cursorOf(key, value.length)
    when (input) {
        is TuiInput.Typed -> {
            val text = input.text.filterNot { it == '\n' || it == '\r' }
            onValueChange(value.substring(0, at) + text + value.substring(at))
            moveCursor(key, at + text.length)
            true
        }
        is TuiInput.Key -> when (input.key) {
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
            TuiKey.HOME -> { moveCursor(key, 0); true }
            TuiKey.END -> { moveCursor(key, value.length); true }
            else -> false
        }
    }
}

fun branchSpans(mark: BranchMark = BranchMark.PLAIN): List<Span> {
    val accent = Look.Foreground(theme.primary)
    return when (mark) {
        BranchMark.PLAIN -> listOf(Span(BRANCH_GUIDE, Look.Foreground(theme.outline)), Span(BRANCH_GAP))
        BranchMark.PATH -> listOf(Span(BRANCH_PATH, accent), Span(BRANCH_GAP))
        BranchMark.SELECTED -> listOf(Span(BRANCH_TURN, accent), Span(Glyph.DOT, accent), Span(" "))
    }
}

fun toggleSpans(checked: Boolean): List<Span> = listOf(
    Span(Glyph.TOGGLE_OPEN, Look.Foreground(theme.onSurfaceVariant)),
    Span(if (checked) Glyph.TOGGLE_ON else Glyph.TOGGLE_OFF, Look.Foreground(theme.primary), Look.Bold),
    Span(Glyph.TOGGLE_CLOSE, Look.Foreground(theme.onSurfaceVariant))
)

fun TuiFrame.toggleBox(checked: Boolean) = row { spans(toggleSpans(checked)) }

fun TuiFrame.progressBar(fraction: Double, color: UInt, width: Int) = row { progressCells(fraction, color, width) }

fun TuiFrame.progressCells(fraction: Double, color: UInt, width: Int) {
    val filled = (fraction.coerceIn(0.0, 1.0) * width).toInt()
    text(BAR_FILLED.repeat(filled), Look.Foreground(color))
    text(BAR_EMPTY.repeat(width - filled), Look.Foreground(theme.outlineVariant))
}

fun TuiFrame.note(value: String, vararg looks: Look) = row {
    text("   ")
    paragraph(value, *looks)
}

fun TuiFrame.keyHints(hints: List<Pair<Key, Text>>) = row {
    hints.forEach { (key, label) ->
        text(" ${key.sign}", Look.Foreground(theme.primary), Look.Bold)
        text(" ${Tr(label)} ", Look.Foreground(theme.onSurfaceVariant))
    }
    filler()
}

fun TuiFrame.sectionHeader(title: String) = text(" $title", Look.Foreground(theme.primary), Look.Bold)

fun TuiFrame.dialog(
    scope: String,
    title: String,
    onDismiss: () -> Unit,
    confirm: Pair<String, () -> Unit>? = null,
    dismiss: Pair<String, () -> Unit>? = null,
    width: Int = DIALOG_WIDTH,
    confirmEnabled: Boolean = true,
    content: TuiFrame.() -> Unit
) = overlay(scope, onDismiss) {
    column(Look.Center) {
        popup(theme.surfaceContainerHigh, width.coerceAtMost(size.columns - POPUP_MARGIN * 2), title) {
            column(Look.Scroll, Look.Flex) { content() }
            if (confirm != null || dismiss != null) {
                row {
                    filler()
                    dismiss?.let { (label, action) -> button("$scope.dismiss", label, onClick = action) }
                    text(" ")
                    confirm?.let { (label, action) -> button("$scope.confirm", label, enabled = confirmEnabled, onClick = action) }
                    text(" ")
                }
            }
        }
    }
}

fun TuiFrame.dialogListRows(otherRows: Int, withButtons: Boolean): Int =
    (size.rows - 2 * DIALOG_MARGIN_ROWS - DIALOG_BORDER_ROWS - otherRows - if (withButtons) DIALOG_BUTTON_ROWS else 0).coerceAtLeast(MIN_LIST_ROWS)

fun TuiFrame.pickerListRows(otherRows: Int = 0, withButtons: Boolean = false): Int = dialogListRows(PICKER_FILTER_ROWS + otherRows, withButtons)

fun TuiFrame.pageRowWidth(): Int = size.columns - ROW_PADDING_COLUMNS

fun TuiFrame.dialogRowWidth(width: Int = DIALOG_WIDTH): Int = width.coerceAtMost(size.columns - POPUP_MARGIN * 2) - DIALOG_BORDER_COLUMNS - ROW_PADDING_COLUMNS

private fun TuiFrame.popup(container: UInt, width: Int, title: String? = null, content: TuiFrame.() -> Unit) {
    val border = title?.let { Look.Window(" $it ") } ?: Look.rounded(theme.outlineVariant)
    row(Look.ClearUnder) {
        space(columns = POPUP_MARGIN)
        column(Look.Background(container), border, Look.width(width), Look.maxHeight(size.rows - 2 * DIALOG_MARGIN_ROWS)) { content() }
        space(columns = POPUP_MARGIN)
    }
}

private const val BRANCH_GUIDE = "│"
private const val BRANCH_PATH = "┃"
private const val BRANCH_TURN = "┗━"
private const val BRANCH_GAP = "   "
private const val BAR_FILLED = "█"
private const val BAR_EMPTY = "░"
private const val DIALOG_WIDTH = 56
private const val FIELD_LABEL_WIDTH = 14
private const val FIELD_VALUE_WIDTH = 34
private const val ELLIPSIS = "…"
private const val POPUP_MARGIN = 1
private const val DIALOG_MARGIN_ROWS = 3
private const val DIALOG_BORDER_ROWS = 2
private const val DIALOG_BORDER_COLUMNS = 2
private const val ROW_PADDING_COLUMNS = 2
private const val DIALOG_BUTTON_ROWS = 1
private const val PICKER_FILTER_ROWS = 1
private const val MIN_LIST_ROWS = 4