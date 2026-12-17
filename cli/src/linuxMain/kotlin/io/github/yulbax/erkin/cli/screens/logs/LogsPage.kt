package io.github.yulbax.erkin.cli.screens.logs

import io.github.yulbax.erkin.cli.tui.keyRow
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.PageSearch
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.NoteTone
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.cli.tui.pageRowWidth
import io.github.yulbax.erkin.cli.tui.wrap
import io.github.yulbax.erkin.ui.viewmodel.LogColors
import io.github.yulbax.erkin.ui.viewmodel.LogLine
import io.github.yulbax.erkin.util.LogLevel
import kotlinx.coroutines.flow.Flow

class LogsPage(models: TuiModels, private val navigator: Navigator) : Page {
    private val session = LogsSession(models, navigator)

    override val header: PageHeader
        get() = PageHeader(
            session.visible().size.takeIf { it > 0 }?.let { Tr(Text.tui_count_log_entries, it) },
            listOfNotNull(
                HeaderNote("≥ ${Tr(session.minLevel.label)}", NoteTone.WARNING).takeIf { session.minLevel != LogLevel.INFO }
            )
        )

    override val changes: Flow<Any?> = models.diagnostics.feed.entries

    override val search: PageSearch get() = session.search

    override val keys: Keys get() = keysOf(null)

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
            keyRow(rowKey(line), { keysOf(line) }) { entry(line, rowsOf(index).take(shown)) }
        }
    }

    private fun keysOf(line: LogLine?) = Keys(
        Button(Key.ENTER, Text.tui_key_details, line != null) { line?.let(session::toggle) } over
            Button(Key.S, Text.tui_key_save) { session.save() },
        navigator.search over navigator.tabs,
        Button(Key.W, Text.tui_key_level) { session.chooseLevel() } over
            Button(Key.D, Text.tui_key_clear) { session.clear() },
        navigator.power
    )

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
