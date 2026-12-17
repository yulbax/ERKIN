package io.github.yulbax.erkin.cli.screens.settings

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.toggleSpans
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

class SettingsPage(models: TuiModels, private val navigator: Navigator) : Page {
    private val session = SettingsSession(models, navigator)

    override val changes: Flow<Any?> = merge(models.settings.uiState, models.settings.hwid)

    override fun TuiFrame.content() {
        val sections = settingSections(session, session.view())
        val items = sections.flatMap { section -> listOf(TableItem.Header(Tr(section.title))) + section.rows.map { settingRow(it) } }
        val columns = listOf(Column(ColumnWidth.Rest), Column(ColumnWidth.Content(max = (size.columns - 2) / 2), Align.END))
        table(LIST_KEY, columns, items, Look.Flex)
        session.backupChoice?.let { backupChoice(it) { session.backupChoice = null } }
    }

    private fun TuiFrame.settingRow(row: SettingRow): TableItem.Row {
        val muted = Look.Foreground(theme.onSurfaceVariant)
        val value = when (val shown = row.value) {
            is SettingValue.Label -> Cell(shown.text, muted)
            is SettingValue.Cycle ->
                if (isFocused(row.key)) Cell("${Glyph.STEP_BACK} ${shown.text} ${Glyph.STEP_FORWARD}", Look.Foreground(theme.primary)) else Cell(shown.text, muted)
            is SettingValue.Toggle -> Cell(toggleSpans(shown.on))
            SettingValue.Action -> Cell(Glyph.CHEVRON, muted)
        }
        return TableItem.Row(row.key, listOf(Cell(row.title), value), keys = { keysOf(row) })
    }

    private fun keysOf(row: SettingRow) = Keys(
        Button(Key.ENTER, Text.tui_key_change) { row.activate() } over
            Button(Key.SPACE, Text.tui_key_switch, row.value is SettingValue.Toggle) { row.activate() },
        Button(Key.LEFT_RIGHT, Text.tui_key_turn, row.value is SettingValue.Cycle) { step -> (row.value as? SettingValue.Cycle)?.step?.invoke(step) } over
            navigator.tabs,
        navigator.power
    )

    private companion object {
        const val LIST_KEY = "settings"
    }
}
