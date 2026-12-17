package io.github.yulbax.erkin.cli.screens.home

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.cli.tui.branchSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.screens.formatDateTime
import io.github.yulbax.erkin.proxy.ServerAddress
import io.github.yulbax.erkin.data.server.endpoint
import io.github.yulbax.erkin.data.server.ServerNode
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.cli.screens.PageSearch
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.chainLabel
import io.github.yulbax.erkin.cli.screens.color
import io.github.yulbax.erkin.cli.screens.formatBytes
import io.github.yulbax.erkin.cli.screens.formatDate
import io.github.yulbax.erkin.cli.screens.label
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.screens.serversCount
import io.github.yulbax.erkin.cli.screens.summary
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.BranchMark
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.NoteTone
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.SubscriptionUsage
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.proxy.ProxyProtocol
import io.github.yulbax.erkin.ui.viewmodel.ServersUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import kotlin.time.Clock

private val theme get() = Theme.current

class HomePage(private val models: TuiModels, navigator: Navigator) : Page {
    private val session = HomeSession(models, navigator)

    override val header: PageHeader
        get() {
            val state = models.servers.uiState.value
            return PageHeader(
                state.servers.count { !it.hidden }.takeIf { it > 0 }?.let { Tr(Text.tui_count_servers, it) },
                listOfNotNull(
                    HeaderNote("${Glyph.PING} ${(state.test.done * PERCENT).toInt()}%", NoteTone.WARNING).takeIf { state.test.running },
                    HeaderNote(Tr(Text.servers_selected, session.marks.ids.size)).takeIf { session.marks.active }
                )
            )
        }

    override val changes: Flow<Any?> = merge(models.servers.login, models.servers.existingSubscription)

    override val search: PageSearch get() = session.search

    override val keys: Keys get() = session.keysOf(null)

    override fun TuiFrame.content() {
        val state = models.servers.uiState.value
        val rows = session.rows()
        if (state.loaded && rows.isEmpty()) pageMessage(Tr(if (session.query.isNullOrBlank()) Text.servers_empty else Text.servers_search_empty))
        val whole = state.tree.wholeGroup
        val selectedAt = rows.indexOfFirst { it.parent != null && it.isActive(state, whole) }
        val items = rows.mapIndexed { index, row ->
            homeRow(row, state, row.isActive(state, whole), pathMark(rows, index, selectedAt))
        }
        table(LIST_KEY, COLUMNS, items, Look.Flex)
        homeOverlays(session)
    }

    override fun onBack(): Boolean = when {
        session.marks.active -> {
            session.marks.clear()
            true
        }
        else -> false
    }

    private fun pathMark(rows: List<HomeRow>, index: Int, selectedAt: Int): BranchMark =
        if (selectedAt >= 0 && rows[index].parent == rows[selectedAt].parent) BranchMark.of(index, selectedAt) else BranchMark.PLAIN

    private fun typeOf(server: ServerEntity, state: ServersUiState): String = chainLabel(server, state.servers) ?: server.type

    private fun details(row: HomeRow, state: ServersUiState): String? = when (row) {
        is HomeRow.Server -> serverDetails(row.server, state)
        is HomeRow.Group -> groupDetails(row.node)
        is HomeRow.Whole -> null
    }

    private fun serverDetails(server: ServerEntity, state: ServersUiState): String? =
        chainLabel(server, state.servers) ?: server.endpoint()?.let { endpoint ->
            listOfNotNull(server.type, endpoint.address.label(), endpoint.transport, endpoint.security?.label).joinToString(DETAILS_SEPARATOR)
        }

    private fun groupDetails(node: ServerNode.Group): String = listOfNotNull(
        serversCount(node.members.size),
        node.usage?.traffic(),
        node.usage?.expiry(),
        node.updatedAt?.let { Tr(Text.subscription_updated, formatDateTime(it)) },
        node.notes?.announce?.lines()?.joinToString(" ")?.takeIf { it.isNotBlank() }
    ).joinToString(DETAILS_SEPARATOR)

    private fun TuiFrame.homeRow(row: HomeRow, state: ServersUiState, active: Boolean, mark: BranchMark): TableItem {
        val branch = if (row.parent != null) branchSpans(mark) else emptyList()
        val shown = when (row) {
            is HomeRow.Server -> row.server
            is HomeRow.Group -> row.node.current.takeUnless { row.node.wholeGroup }
            is HomeRow.Whole -> null
        }
        val dim = if (row is HomeRow.Server && row.server.hidden) arrayOf<Look>(Look.Dim) else emptyArray()
        val refreshing = row is HomeRow.Group && row.node.id in state.refreshing
        val cells = if (row is HomeRow.Whole) {
            listOf(Cell(lead(row, active)), Cell(branch + nameSpans(row, active, dim), span = COLUMNS.size - 1, trailing = listOf(Span(state.balancerMode.summary(), muted()))))
        } else {
            listOf(
                Cell(lead(row, active)),
                Cell(branch + nameSpans(row, active, dim)),
                if (refreshing) Cell(Glyph.REFRESH, muted()) else Cell.EMPTY,
                shown?.let { result(it.id, state) } ?: Cell.EMPTY,
                shown?.let { Cell(typeOf(it, state), muted(), *dim) } ?: Cell.EMPTY
            )
        }
        return TableItem.Row(
            row.key,
            cells,
            details = { details(row, state) },
            keys = { session.keysOf(row, ::requestFocus) }
        )
    }

    private fun lead(row: HomeRow, active: Boolean): List<Span> = when {
        session.marks.active && row.ids.isNotEmpty() -> toggleSpans(session.marks.allOf(row.ids)) + Span(" ")
        active && row.parent == null && !session.marks.active -> listOf(Span(" ${Glyph.DOT}  ", Look.Foreground(theme.primary)))
        else -> emptyList()
    }

    private fun nameSpans(row: HomeRow, active: Boolean, dim: Array<Look>): List<Span> {
        val name = Look.Foreground(if (active) theme.primary else theme.onSurface)
        return when (row) {
            is HomeRow.Server -> listOfNotNull(
                Span("$CHAIN_MARK ", muted()).takeIf { row.server.kind is ServerKind.Chain },
                Span(serverName(row.server.name), name, *dim)
            )
            is HomeRow.Group -> groupSpans(row, active)
            is HomeRow.Whole -> listOf(Span("$WHOLE_MARK ${Tr(Text.server_group_whole)}", name))
        }
    }

    private fun groupSpans(row: HomeRow.Group, active: Boolean): List<Span> {
        val node = row.node
        val arrow = if (active) arrayOf(Look.Foreground(theme.primary), Look.Bold) else arrayOf(muted())
        val current = Look.Foreground(if (active) theme.primary else theme.onSurfaceVariant)
        return listOf(
            Span("${if (row.expanded) EXPANDED else COLLAPSED} ", *arrow, Look.Click { session.setExpanded(node.id, !row.expanded) }),
            Span(node.name, Look.Bold, Look.Foreground(if (active) theme.primary else theme.onSurface)),
            Span(DETAILS_SEPARATOR, Look.Foreground(theme.outline)),
            Span(if (node.wholeGroup) "$WHOLE_MARK ${Tr(Text.server_group_whole)}" else serverName(node.current.name), current)
        )
    }

    private fun result(id: Long, state: ServersUiState): Cell {
        val probe = state.results[id]
        return when {
            id in state.testingIds -> Cell(WAITING, muted())
            probe != null -> Cell(probe.label(), Look.Foreground(probe.color()))
            else -> Cell.EMPTY
        }
    }

    private fun muted() = Look.Foreground(theme.onSurfaceVariant)

    private companion object {
        const val LIST_KEY = "home"
        const val EXPANDED = "▾"
        const val COLLAPSED = "▸"
        const val CHAIN_MARK = "⇄"
        const val WHOLE_MARK = "◎"
        const val WAITING = "···"
        const val RESULT_WIDTH = 12
        const val LEAD_WIDTH = 4
        const val DETAILS_SEPARATOR = " · "
        val TYPE_WIDTH = ProxyProtocol.entries.maxOf { it.wire.length }
        val COLUMNS = listOf(
            Column(ColumnWidth.Fixed(LEAD_WIDTH)),
            Column(ColumnWidth.Rest, gap = 0),
            Column(),
            Column(ColumnWidth.Fixed(RESULT_WIDTH), Align.END, gap = 0),
            Column(ColumnWidth.Content(max = TYPE_WIDTH), Align.END)
        )
        const val PERCENT = 100
    }
}

private fun HomeRow.isActive(state: ServersUiState, whole: ServerGroupEntity?): Boolean = when (this) {
    is HomeRow.Server -> whole == null && server.id == state.selected?.id
    is HomeRow.Group -> whole?.id == node.id || (whole == null && node.current.id == state.selected?.id)
    is HomeRow.Whole -> whole?.id == node.id
}

private fun ServerAddress.label(): String = if (':' in host) "[$host]:$port" else "$host:$port"

private fun SubscriptionUsage.traffic(): String? = takeIf { total > 0 }?.let { "${formatBytes(used)} / ${formatBytes(total)}" }

private fun SubscriptionUsage.expiry(): String? = takeIf { expire > 0 }?.let {
    if (expire <= Clock.System.now().epochSeconds) Tr(Text.subscription_expired) else Tr(Text.subscription_expires, formatDate(expire))
}
