package io.github.yulbax.erkin.cli.screens.logs

import io.github.yulbax.erkin.cli.screens.PageSearch
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.saveFile
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.ui.viewmodel.LogLine
import io.github.yulbax.erkin.ui.viewmodel.LogView
import io.github.yulbax.erkin.util.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class LogsSession(private val models: TuiModels, private val navigator: Navigator) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val view = LogView()
    private var lastShown = NONE
    private val opened = mutableSetOf<Long>()
    val query: String get() = view.query
    val minLevel: LogLevel get() = view.minLevel

    fun visible(): List<LogLine> = view.visible(models.diagnostics.feed.entries.value)

    fun follows(focused: Long?, last: Long): Boolean {
        val following = lastShown == NONE || focused == null || focused == lastShown
        lastShown = last
        return following
    }

    fun idle() {
        lastShown = NONE
    }

    fun text(line: LogLine): String = if (line.sequence in opened) line.full else line.summary

    fun toggle(line: LogLine) {
        if (!line.multiline) return
        if (!opened.remove(line.sequence)) opened += line.sequence
    }

    val search: PageSearch get() = PageSearch(query, ::setQuery)

    fun chooseLevel() {
        val options = LogLevel.entries.map { level -> ChoiceOption(Tr(level.label)) { setLevel(level) } }
        navigator.ask(Ask.Choice(Tr(Text.tui_level_title), options, LogLevel.entries.indexOf(minLevel)))
    }

    fun save() = navigator.ask(Ask.Input(Tr(Text.export_logs), SAVE_FILE) { path ->
        scope.launch { navigator.saveFile(path, models.diagnostics.collect()) }
    })

    fun clear() = navigator.ask(Ask.Confirm(Tr(Text.logs_clear_title)) {
        lastShown = NONE
        scope.launch { models.diagnostics.clear() }
    })

    private fun setLevel(level: LogLevel) {
        view.showFrom(level)
        lastShown = NONE
    }

    private fun setQuery(value: String) {
        view.search(value)
        lastShown = NONE
    }

    private companion object {
        const val NONE = -1L
        const val SAVE_FILE = "erkin-log.txt"
    }
}
