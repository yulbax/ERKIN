package io.github.yulbax.erkin.cli.screens.logs

import io.github.yulbax.erkin.cli.screens.PageSearch
import io.github.yulbax.erkin.cli.screens.KeyHint
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.NoteTone
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.cursorRow
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.cli.tui.pageRowWidth
import io.github.yulbax.erkin.cli.tui.wrap
import io.github.yulbax.erkin.ui.viewmodel.LogColors
import io.github.yulbax.erkin.ui.viewmodel.LogLine
import io.github.yulbax.erkin.util.LogLevel
import kotlinx.coroutines.flow.Flow

private enum class LogsKey(val char: Char, val label: Text, val brief: Boolean, val act: LogsSession.() -> Unit) {
    LEVEL('l', Text.tui_key_level, true, LogsSession::chooseLevel),
    SAVE('w', Text.save, true, LogsSession::save),
    CLEAR('C', Text.logs_clear, true, LogsSession::clear);

    fun hint() = KeyHint(char.toString(), Tr(label), brief)

    companion object {
        fun of(char: Char?): LogsKey? = entries.firstOrNull { it.char == char }
    }
}

class LogsPage(models: TuiModels, navigator: Navigator) : Page {
    private val session = LogsSession(models, navigator)

    override val header: PageHeader
        get() = PageHeader(
            session.visible().size.takeIf { it > 0 }?.let { Tr(Text.tui_count_log_entries, it) },
            listOfNotNull(
                HeaderNote("≥ ${Tr(session.minLevel.label)}", NoteTone.WARNING).takeIf { session.minLevel != LogLevel.INFO },
                HeaderNote("${Glyph.SEARCH} ${session.query}").takeIf { session.query.isNotEmpty() }
            )
        )

    override val changes: Flow<Any?> = models.diagnostics.feed.entries

    override val search: PageSearch get() = session.search

    override val hints: List<KeyHint>
        get() = listOf(KeyHint("Enter", Tr(Text.tui_key_expand))) + LogsKey.entries.map { it.hint() } +
            KeyHint("PgUp/PgDn", Tr(Text.tui_key_scroll), brief = false)

    override fun TuiFrame.content() {
        val lines = session.visible()
        if (lines.isEmpty()) {
            pageMessage(Tr(Text.logs_empty))
            session.idle()
            return
        }
        val last = lines.last()
        val focused = lines.firstOrNull { isFocused(rowKey(it)) }
        if (session.follows(focused?.sequence, last.sequence) && focused !== last) requestFocus(rowKey(last))
        val width = (pageRowWidth() - PREFIX_WIDTH).coerceAtLeast(MIN_MESSAGE_WIDTH)
        val wrapped = HashMap<Int, List<String>>()
        val rowsOf = { index: Int -> wrapped.getOrPut(index) { wrap(session.text(lines[index]), width) } }
        list(LIST_KEY, lines.size, arrayOf(Look.Flex), itemKey = { rowKey(lines[it]) }, itemLines = { rowsOf(it).size }) { index, shown ->
            val line = lines[index]
            cursorRow(rowKey(line), onActivate = { session.toggle(line) }) { entry(line, rowsOf(index).take(shown)) }
        }
    }

    override fun onKey(input: TuiInput): Boolean {
        val key = LogsKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session)
        return true
    }

    private fun TuiFrame.entry(line: LogLine, rows: List<String>) {
        val message = Look.Foreground(COLORS.message(line.level).toUInt())
        column(Look.GrowWidth) {
            rows.forEachIndexed { index, text ->
                row {
                    if (index == 0) {
                        text(line.level.symbol, Look.Foreground(COLORS.level(line.level).toUInt()), Look.Bold)
                        text(" ")
                        text(line.time.padEnd(TIME_WIDTH), Look.Foreground(COLORS.time.toUInt()))
                        text(" ")
                    } else {
                        text(" ".repeat(PREFIX_WIDTH))
                    }
                    text(text, message)
                }
            }
        }
    }

    private fun rowKey(line: LogLine) = "log.${line.sequence}"

    private companion object {
        const val LIST_KEY = "logs"
        const val TIME_WIDTH = 8
        const val PREFIX_WIDTH = 1 + 1 + TIME_WIDTH + 1
        const val MIN_MESSAGE_WIDTH = 10
        val COLORS = LogColors.Dark
    }
}
