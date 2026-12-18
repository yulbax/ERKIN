package io.github.yulbax.erkin.cli.screens.apps

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.AppFilter
import io.github.yulbax.erkin.ui.viewmodel.AppInfo
import io.github.yulbax.erkin.ui.viewmodel.AppScope
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices

private val theme get() = Theme.current

internal val CHANNELS = listOf(ConnectionType.VPN, ConnectionType.BYEDPI, ConnectionType.DIRECT, ConnectionType.BLOCK, ConnectionType.BYPASS)

internal fun appKeys(session: AppsSession, app: AppInfo?): Keys {
    fun route(key: Key, type: ConnectionType) = Button(key, type.label, app != null) { app?.let { session.setChannel(type, it) } }
    return Keys(
        Button(Key.ENTER, Text.tui_key_select, app != null) { app?.let(session::choose) } over
            Button(Key.SPACE, Text.tui_key_mark, app != null) { app?.let(session::toggleMark) },
        session.navigator.search over Button(Key.I, Text.apps_inherit, app != null) { app?.let(session::inherit) },
        route(Key.V, ConnectionType.VPN) over route(Key.B, ConnectionType.BYEDPI),
        route(Key.D, ConnectionType.DIRECT) over route(Key.X, ConnectionType.BLOCK),
        route(Key.G, ConnectionType.BYPASS) over Button(Key.S, Text.tui_key_server, app != null) { app?.let(session::chooseServer) },
        Button(Key.E, Text.tui_key_all) { session.toggleAll() } over Button(Key.W, Text.tui_key_filter) { session.filter() },
        Button(Key.A, Text.tui_key_add) { session.addProgram() } over
            Button(Key.F1, Text.tui_key_help) { session.showRouting() },
        session.navigator.power
    )
}

internal class AppsView(
    val apps: List<AppInfo>,
    val scope: AppScope,
    val visible: List<AppInfo>,
    val programs: List<AppInfo>,
    val filter: AppFilter?,
    val choices: ServerChoices,
    val marked: Set<String>,
    val query: String
) {
    val empty: Boolean = visible.isEmpty() && programs.isEmpty()
}

internal val AppScope.label: Text
    get() = when (this) {
        AppScope.ALL -> Text.apps_filter_all
        AppScope.SYSTEM -> Text.apps_filter_system
        AppScope.MAIN -> Text.apps_scope_main
        AppScope.EVERYTHING -> Text.apps_scope_everything
    }

internal fun AppFilter.caption(choices: ServerChoices): String = when (this) {
    is AppFilter.Channel -> Tr(type.label)
    AppFilter.Inherits -> Tr(Text.apps_inherits)
    is AppFilter.Server -> choices.label(ConnectionType.VPN, serverId)?.let { serverName(it.name) }.orEmpty()
}

internal fun appRow(session: AppsSession, view: AppsView, app: AppInfo): TableItem.Row {
    val server = view.choices.labelFor(app)
    val muted = Look.Foreground(theme.onSurfaceVariant)
    val channel = if (app.inheritsFromLauncher) listOf(Span(Tr(Text.apps_inherits), muted)) else listOfNotNull(
        Span(Tr(app.connectionType.label), Look.Foreground(app.connectionType.color())),
        Span(" · ", muted).takeIf { server != null },
        Span("${Glyph.WARNING} ", Look.Foreground(theme.warning)).takeIf { server?.unreachable == true },
        server?.let { Span(serverName(it.name), muted) }
    )
    return TableItem.Row(
        appKey(app),
        listOf(
            if (view.marked.isEmpty()) Cell.EMPTY else Cell(toggleSpans(app.packageName in view.marked)),
            Cell(app.name),
            Cell(channel),
            app.inheritedFrom?.let { Cell(Tr(Text.apps_inherited_from, it), muted) } ?: Cell.EMPTY
        ),
        details = { app.path ?: app.packageName },
        keys = { appKeys(session, app) }
    )
}

internal fun appKey(app: AppInfo) = "app.${app.packageName}"
