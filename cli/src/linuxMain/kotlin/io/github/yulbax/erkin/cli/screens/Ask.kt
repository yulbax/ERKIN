package io.github.yulbax.erkin.cli.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.PickerFilter
import io.github.yulbax.erkin.cli.tui.pickerDialog
import io.github.yulbax.erkin.cli.tui.pickerInput
import io.github.yulbax.erkin.cli.tui.pickerListRows
import io.github.yulbax.erkin.cli.tui.dialogListRows
import io.github.yulbax.erkin.cli.tui.dialogRowWidth
import io.github.yulbax.erkin.cli.tui.selectionSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.wrap
import io.github.yulbax.erkin.cli.tui.textWidth
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.inputLine

sealed interface Ask {
    val initialFocus: String? get() = null

    class Input(
        val label: String,
        initial: String = "",
        val masked: Boolean = false,
        val maxLength: Int = Int.MAX_VALUE,
        val onCancel: () -> Unit = {},
        val onSubmit: (String) -> Unit
    ) : Ask {
        var value: String = initial
    }

    class Confirm(val question: String, val onYes: () -> Unit) : Ask

    class Choice(val title: String, val sections: List<ChoiceSection>) : Ask {
        constructor(title: String, options: List<ChoiceOption>, current: Int? = null) : this(title, listOf(ChoiceSection(null, options, current)))

        private val starts: List<Int> = sections.runningFold(0) { start, section -> start + section.options.size }
        val options: List<ChoiceOption> = sections.flatMap { it.options }
        val marked: Set<Int> = sections.indices.mapNotNullTo(HashSet()) { index -> sections[index].current?.takeIf { it >= 0 }?.plus(starts[index]) }
        override val initialFocus: String? =
            sections.indices.lastOrNull { (sections[it].current ?: -1) >= 0 }?.let { starts[it] + checkNotNull(sections[it].current) }?.let(::choiceKey)
        var query: String by mutableStateOf("")
        val filtered: Boolean get() = options.size > FILTER_FROM

        fun startOf(section: Int): Int = starts[section]
    }
}

class ChoiceSection(val title: String?, val options: List<ChoiceOption>, val current: Int? = null)

class ChoiceOption(val label: String, val note: String? = null, val onPick: () -> Unit)

private val theme get() = Theme.current

internal fun TuiFrame.askOverlay(ask: Ask, close: () -> Unit) {
    when (ask) {
        is Ask.Input -> overlay("ask.input", onDismiss = {
            close()
            ask.onCancel()
        }) {
            val label = " ${ask.label} › "
            val cancel = {
                close()
                ask.onCancel()
            }
            val keys = Keys(
                Button(Key.ENTER, Text.tui_key_done) {
                    close()
                    ask.onSubmit(ask.value)
                } over Button(Key.ESCAPE, Text.cancel) { cancel() }
            )
            strip(keys) {
                row {
                    text(label, Look.Foreground(theme.primary), Look.Bold)
                    inputLine(INPUT_KEY, ask.value, { ask.value = it.take(ask.maxLength) }, (size.columns - textWidth(label) - 1).coerceAtLeast(1), ask.masked, keys::pressEnter)
                }
            }
        }
        is Ask.Confirm -> overlay("ask.confirm", onDismiss = close) {
            val keys = Keys(
                Button(Key.ENTER, Text.tui_key_yes) {
                    close()
                    ask.onYes()
                } over Button(Key.ESCAPE, Text.tui_key_no) { close() }
            )
            strip(keys, Look.Focusable(CONFIRM_KEY, onActivate = keys::pressEnter, onInput = keys::press)) {
                wrap(ask.question, size.columns - 2).forEach { text(" $it", Look.Bold) }
            }
        }
        is Ask.Choice -> {
            val filter = PickerFilter(ask.query) { ask.query = it }
            val pick = { option: ChoiceOption ->
                close()
                option.onPick()
            }
            val rows: TuiFrame.() -> Unit = {
                val searching = ask.filtered && ask.query.isNotEmpty()
                val items = ask.sections.withIndex().flatMap { (number, section) ->
                    val start = ask.startOf(number)
                    val shown = section.options.withIndex().filter { (_, option) -> !ask.filtered || filter.matches(option.label, option.note) }
                    val gap = if (number > 0 && !searching && shown.isNotEmpty()) listOf(TableItem.Header(section.title.orEmpty())) else emptyList()
                    gap + shown.map { (offset, option) ->
                        val index = start + offset
                        TableItem.Row(
                            choiceKey(index),
                            listOf(
                                Cell(selectionSpans(index in ask.marked)),
                                Cell(option.label),
                                option.note?.let { Cell(it, Look.Foreground(theme.onSurfaceVariant)) } ?: Cell.EMPTY
                            ),
                            onActivate = { pick(option) },
                            onInput = pickerInput(filter)
                        )
                    }
                }
                val rows = if (ask.filtered) pickerListRows() else dialogListRows(otherRows = 0, withButtons = false)
                table(CHOICE_LIST_KEY, CHOICE_COLUMNS, items, Look.maxHeight(rows), width = dialogRowWidth())
            }
            if (ask.filtered) pickerDialog("ask.choice", ask.title, filter, Tr(Text.tui_filter_hint), close, content = rows)
            else dialog("ask.choice", ask.title, onDismiss = close, content = rows)
        }
    }
}

private fun TuiFrame.strip(keys: Keys, vararg looks: Look, content: TuiFrame.() -> Unit) {
    column(Look.Flex) {
        filler()
        column(Look.ClearUnder, Look.Background(theme.surface), *looks) {
            separator(Look.Foreground(theme.outlineVariant))
            content()
            keyBarRows(keys)
        }
    }
}

private fun choiceKey(index: Int) = "ask.choice.$index"

private const val CHOICE_LIST_KEY = "ask.choice.list"
private val CHOICE_COLUMNS = listOf(Column(ColumnWidth.Fixed(2)), Column(ColumnWidth.Rest, gap = 0), Column(align = Align.END))
private const val INPUT_KEY = "ask.input.field"
private const val CONFIRM_KEY = "ask.confirm.answer"
private const val FILTER_FROM = 8
