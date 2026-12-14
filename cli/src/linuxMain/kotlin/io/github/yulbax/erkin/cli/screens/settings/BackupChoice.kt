package io.github.yulbax.erkin.cli.screens.settings

import io.github.yulbax.erkin.cli.tui.Align
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.dialogListRows
import io.github.yulbax.erkin.cli.tui.dialogRowWidth
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.data.BackupSection
import io.github.yulbax.erkin.data.BackupSelection

internal class BackupChoice(
    val title: Text,
    val confirm: Text,
    val offered: List<BackupSection>,
    val onConfirm: (BackupSelection) -> Unit
) {
    var checked: Set<BackupSection> by mutableStateOf(BackupSection.checkedAmong(offered))
        private set

    fun toggle(section: BackupSection) {
        checked = if (section in checked) checked - section else checked + section
    }
}

internal fun TuiFrame.backupChoice(choice: BackupChoice, close: () -> Unit) {
    val confirm = {
        close()
        choice.onConfirm(BackupSelection.of(choice.checked))
    }
    dialog(SCOPE, Tr(choice.title), close, Tr(choice.confirm) to confirm, Tr(Text.cancel) to close, confirmEnabled = choice.checked.isNotEmpty()) {
        val items = choice.offered.map { section ->
            val toggle = { choice.toggle(section) }
            TableItem.Row(
                "$SCOPE.${section.name}",
                listOf(Cell(Tr(section.title)), Cell(toggleSpans(section in choice.checked))),
                onActivate = toggle,
                onInput = { input -> ((input as? TuiInput.Typed)?.shortcut == ' ').also { if (it) toggle() } }
            )
        }
        table(LIST_KEY, COLUMNS, items, Look.maxHeight(dialogListRows(otherRows = 0, withButtons = true)), width = dialogRowWidth())
    }
}

private val BackupSection.title: Text
    get() = when (this) {
        BackupSection.SETTINGS -> Text.settings
        BackupSection.APPS -> Text.applications
        BackupSection.PROFILES -> Text.backup_servers
        BackupSection.RULES -> Text.rules_title
        BackupSection.HWID -> Text.hwid
    }

private const val SCOPE = "backup"
private const val LIST_KEY = "backup.list"
private val COLUMNS = listOf(Column(ColumnWidth.Rest), Column(align = Align.END))
