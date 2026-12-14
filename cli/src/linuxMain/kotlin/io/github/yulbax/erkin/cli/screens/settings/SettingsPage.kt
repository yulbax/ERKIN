package io.github.yulbax.erkin.cli.screens.settings

import io.github.yulbax.erkin.cli.screens.KeyHint
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.keyLabel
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
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.TuiKey
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.toggleSpans
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

class SettingsPage(models: TuiModels, navigator: Navigator) : Page {
    private val session = SettingsSession(models, navigator)

    override val changes: Flow<Any?> = merge(models.settings.uiState, models.settings.hwid)

    override val hints: List<KeyHint>
        get() = listOf(KeyHint("Enter", Tr(Text.edit)), KeyHint("←→", Tr(Text.tui_key_change)), KeyHint(keyLabel(' '), Tr(Text.tui_key_toggle), brief = false))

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
        return TableItem.Row(row.key, listOf(Cell(row.title), value), onActivate = row.activate, onInput = { input -> rowInput(row, input) })
    }

    private fun rowInput(row: SettingRow, input: TuiInput): Boolean = when (val value = row.value) {
        is SettingValue.Toggle -> ((input as? TuiInput.Typed)?.shortcut == ' ').also { if (it) row.activate() }
        is SettingValue.Cycle -> when ((input as? TuiInput.Key)?.key) {
            TuiKey.LEFT -> true.also { value.step(-1) }
            TuiKey.RIGHT -> true.also { value.step(1) }
            else -> false
        }
        else -> false
    }

    private companion object {
        const val LIST_KEY = "settings"
    }
}
