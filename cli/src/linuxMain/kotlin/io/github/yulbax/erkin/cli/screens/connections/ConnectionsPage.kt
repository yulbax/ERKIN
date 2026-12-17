package io.github.yulbax.erkin.cli.screens.connections

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.apps.color
import io.github.yulbax.erkin.cli.screens.NAME_COLUMN_MAX
import io.github.yulbax.erkin.cli.screens.formatBytes
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.ConnectionApp
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.ui.viewmodel.totalTraffic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

class ConnectionsPage(private val models: TuiModels, private val navigator: Navigator) : Page {
    override val header: PageHeader
        get() {
            val connections = models.connections
            val apps = connections.apps.value
            val summary = Tr(Text.connections_summary, apps.size, apps.sumOf { it.activity.active })
            return PageHeader(summary.takeIf { connections.running.value && apps.isNotEmpty() })
        }

    override val changes: Flow<Any?> = models.connections.let { merge(it.running, it.apps, it.serverChoices) }

    override val keys: Keys get() = keysOf(null)

    override fun TuiFrame.content() {
        val connections = models.connections
        val apps = connections.apps.value
        when {
            !connections.running.value -> pageMessage(Tr(Text.connections_off))
            apps.isEmpty() -> pageMessage(Tr(Text.connections_empty))
            else -> {
                val servers = connections.serverChoices.value
                trafficSummary(apps.totalTraffic(), apps.sumOf { it.activity.attempts })
                space(rows = 1)
                table(LIST_KEY, COLUMNS, apps.map { appRow(it, servers) }, Look.Flex)
            }
        }
    }

    private fun appRow(app: ConnectionApp, servers: ServerChoices): TableItem.Row {
        val activity = app.activity
        val route = app.route(servers)?.view(servers)
        return TableItem.Row(
            appKey(app),
            listOf(
                Cell(app.displayName()),
                Cell(Tr(Text.connections_app_line, activity.active, formatBytes(activity.up + activity.down)), Look.Foreground(theme.onSurfaceVariant)),
                if (activity.attempts > 0) Cell(Tr(Text.connections_blocked_badge, activity.attempts), Look.Foreground(ConnectionType.BLOCK.color())) else Cell.EMPTY,
                route?.let { Cell("${Glyph.DOT} ${it.full}", Look.Foreground(it.channel.color())) } ?: Cell.EMPTY
            ),
            keys = { keysOf(app) }
        )
    }

    private fun keysOf(app: ConnectionApp?) = Keys(
        Button(Key.ENTER, Text.tui_key_select, app != null) { app?.let { navigator.open(ConnectionAppPage.ofId(models, navigator, it.id)) } } over
            navigator.tabs,
        navigator.power
    )

    private fun appKey(app: ConnectionApp) = "connections.app.${app.id}"

    private companion object {
        const val LIST_KEY = "connections"
        val COLUMNS = listOf(Column(ColumnWidth.Content(max = NAME_COLUMN_MAX)), Column(), Column(ColumnWidth.Rest), Column(align = Align.END))
    }
}
