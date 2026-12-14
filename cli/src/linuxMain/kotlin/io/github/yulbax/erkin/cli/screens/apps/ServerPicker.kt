package io.github.yulbax.erkin.cli.screens.apps

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.color
import io.github.yulbax.erkin.cli.screens.label
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.screens.serversCount
import io.github.yulbax.erkin.cli.screens.wholeGroupName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.BranchMark
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.PickerFilter
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.TuiKey
import io.github.yulbax.erkin.cli.tui.branchSpans
import io.github.yulbax.erkin.cli.tui.dialogRowWidth
import io.github.yulbax.erkin.cli.tui.pickerDialog
import io.github.yulbax.erkin.cli.tui.pickerInput
import io.github.yulbax.erkin.cli.tui.pickerListRows
import io.github.yulbax.erkin.cli.tui.selectionSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.ServerFolder
import io.github.yulbax.erkin.ui.viewmodel.CurrentServer
import io.github.yulbax.erkin.ui.viewmodel.PickerLead
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerLabel
import io.github.yulbax.erkin.ui.viewmodel.ServerPickerRow
import io.github.yulbax.erkin.ui.viewmodel.serverPickerPage

private val theme get() = Theme.current

internal class ServerPick(expanded: Set<Long>, val lead: PickerLead = PickerLead.MAIN_SERVER) {
    var expanded by mutableStateOf(expanded)
    var query: String = ""
    private var focusPending = true

    fun setExpanded(groupId: Long, open: Boolean) {
        expanded = if (open) expanded + groupId else expanded - groupId
    }

    fun takeFocusKey(current: CurrentServer): String? {
        if (!focusPending) return null
        focusPending = false
        return when (current) {
            CurrentServer.None -> null
            CurrentServer.Main -> "server.main"
            CurrentServer.ByeDpi -> "server.byedpi"
            is CurrentServer.Bound -> "server.${current.serverId}"
        }
    }

    companion object {
        fun opening(choices: ServerChoices, current: CurrentServer?, lead: PickerLead = PickerLead.MAIN_SERVER): ServerPick {
            val group = (current as? CurrentServer.Bound)?.let { choices.groupOf(it.serverId) }
            return ServerPick(setOfNotNull(group), lead)
        }
    }
}

internal fun ServerChoices.menuServer(channel: ConnectionType, serverId: Long?): ServerLabel? {
    if (!canChoose) return null
    val bound = label(channel, serverId)?.let { it.copy(name = serverName(it.name)) }
    return bound ?: main?.let { ServerLabel(Tr(Text.app_server_main, serverName(it.name)), isChain = false) }
}

internal fun TuiFrame.serverPickerDialog(
    pick: ServerPick,
    choices: ServerChoices,
    current: CurrentServer,
    subtitle: String,
    onDismiss: () -> Unit,
    onChoose: (Long?) -> Unit
) {
    pick.takeFocusKey(current)?.let { requestFocus(it) }
    val filter = PickerFilter(pick.query) { pick.query = it }
    val page = serverPickerPage(choices, pick.query, ServerFolder.Root, current, pick.lead)
    val choose = { serverId: Long? ->
        onDismiss()
        onChoose(serverId)
    }
    val title = "${Tr(Text.apps_server_title)} · ${subtitle.take(SUBTITLE_MAX)}"
    pickerDialog("server", title, filter, Tr(Text.tui_filter_hint), onDismiss, SERVER_DIALOG_WIDTH) {
        val items = page.rows.flatMap { row ->
            val members = if (row is ServerPickerRow.Group && row.id in pick.expanded) {
                val group = serverPickerPage(choices, "", ServerFolder.Group(row.id), current, pick.lead).rows
                val checkedAt = group.indexOfFirst { it is ServerPickerRow.Server && it.checked }
                group.mapIndexed { index, member ->
                    serverPickerRow(member, pick, filter, choose, parent = row.id, branch = BranchMark.of(index, checkedAt))
                }
            } else {
                emptyList()
            }
            listOf(serverPickerRow(row, pick, filter, choose, parent = null)) + members
        }
        table(SERVER_LIST_KEY, SERVER_COLUMNS, items, Look.maxHeight(pickerListRows()), width = dialogRowWidth(SERVER_DIALOG_WIDTH))
    }
}

private fun TuiFrame.serverPickerRow(
    row: ServerPickerRow,
    pick: ServerPick,
    filter: PickerFilter,
    choose: (Long?) -> Unit,
    parent: Long?,
    branch: BranchMark? = null
): TableItem.Row {
    val muted = Look.Foreground(theme.onSurfaceVariant)
    fun item(selected: Boolean, name: List<Span>, note: Cell = Cell.EMPTY, result: Cell = Cell.EMPTY, onPick: () -> Unit, onInput: ((TuiInput) -> Boolean)? = null) =
        TableItem.Row(row.focusKey, listOf(Cell(selectionSpans(selected)), Cell(name), note, result), onActivate = onPick, onInput = pickerInput(filter, onInput))
    return when (row) {
        is ServerPickerRow.Main ->
            item(row.checked, listOf(Span(Tr(Text.app_server_main, if (row.wholeGroup) wholeGroupName(row.name) else serverName(row.name)))), onPick = { choose(null) })
        is ServerPickerRow.ByeDpi -> item(row.checked, listOf(Span(Tr(Text.chain_byedpi))), onPick = { choose(null) })
        is ServerPickerRow.Group -> {
            val open = row.id in pick.expanded
            val arrow = if (row.holdsCurrent) arrayOf(Look.Foreground(theme.primary), Look.Bold) else arrayOf(muted)
            item(
                selected = false,
                name = listOf(Span(if (open) Glyph.EXPANDED else Glyph.FOLDER, *arrow), Span(" "), Span(row.name, Look.Bold)),
                note = Cell(listOfNotNull(row.current?.let(::serverName), serversCount(row.count)).joinToString(" · "), muted),
                onPick = { pick.setExpanded(row.id, !open) },
                onInput = { input ->
                    when ((input as? TuiInput.Key)?.key) {
                        TuiKey.RIGHT -> true.also { pick.setExpanded(row.id, true) }
                        TuiKey.LEFT -> true.also { pick.setExpanded(row.id, false) }
                        else -> false
                    }
                }
            )
        }
        is ServerPickerRow.Server -> item(
            selected = row.checked && branch == null,
            name = branch?.let(::branchSpans).orEmpty() +
                Span(serverName(row.name), Look.Foreground(if (row.checked) theme.primary else theme.onSurface)),
            note = listOfNotNull(row.group, row.protocol).joinToString(" · ").ifEmpty { null }?.let { Cell(it, muted) } ?: Cell.EMPTY,
            result = row.result?.let { Cell(it.label(), Look.Foreground(it.color())) } ?: Cell.EMPTY,
            onPick = { choose(row.id) },
            onInput = { input ->
                parent?.takeIf { (input as? TuiInput.Key)?.key == TuiKey.LEFT }?.let { group ->
                    pick.setExpanded(group, false)
                    requestFocus(groupKey(group))
                    true
                } ?: false
            }
        )
    }
}

private fun groupKey(id: Long) = "server.group.$id"

private val ServerPickerRow.focusKey: String
    get() = when (this) {
        is ServerPickerRow.Main -> "server.main"
        is ServerPickerRow.ByeDpi -> "server.byedpi"
        is ServerPickerRow.Group -> groupKey(id)
        is ServerPickerRow.Server -> "server.$id"
    }

private const val SERVER_LIST_KEY = "server.list"
private val SERVER_COLUMNS = listOf(
    Column(ColumnWidth.Fixed(2)),
    Column(ColumnWidth.Rest, gap = 0),
    Column(),
    Column(align = Align.END)
)

private const val SERVER_DIALOG_WIDTH = 64
private const val SUBTITLE_MAX = 24
