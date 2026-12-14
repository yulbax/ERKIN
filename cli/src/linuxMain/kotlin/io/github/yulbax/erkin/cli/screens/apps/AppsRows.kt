package io.github.yulbax.erkin.cli.screens.apps

import io.github.yulbax.erkin.cli.screens.keyLabel
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.AppFilter
import io.github.yulbax.erkin.ui.viewmodel.AppInfo
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices

private val theme get() = Theme.current

internal enum class ChannelKey(val char: Char, val type: ConnectionType, val brief: Boolean) {
    VPN('v', ConnectionType.VPN, true),
    BYEDPI('b', ConnectionType.BYEDPI, true),
    DIRECT('d', ConnectionType.DIRECT, true),
    BLOCK('x', ConnectionType.BLOCK, true),
    BYPASS('p', ConnectionType.BYPASS, false);

    companion object {
        fun of(char: Char?): ChannelKey? = entries.firstOrNull { it.char == char }
    }
}

internal enum class RowKey(val char: Char, val label: Text, val brief: Boolean, val act: AppsSession.(AppInfo) -> Unit) {
    MARK(' ', Text.tui_key_mark, true, AppsSession::toggleMark),
    SERVER('s', Text.apps_server_title, false, AppsSession::chooseServer),
    CONNECTIONS('i', Text.tui_key_connections, false, AppsSession::showConnections);

    val keys: String get() = keyLabel(char)

    companion object {
        fun of(char: Char?): RowKey? = entries.firstOrNull { it.char == char }
    }
}

internal class AppsView(
    val apps: List<AppInfo>,
    val visible: List<AppInfo>,
    val programs: List<AppInfo>,
    val filter: AppFilter?,
    val choices: ServerChoices,
    val marked: Set<String>,
    val query: String
) {
    val empty: Boolean = visible.isEmpty() && programs.isEmpty()
}

internal fun AppFilter.caption(choices: ServerChoices): String = when (this) {
    is AppFilter.Channel -> Tr(type.label)
    is AppFilter.Server -> choices.label(ConnectionType.VPN, serverId)?.let { serverName(it.name) }.orEmpty()
}

internal fun appRow(session: AppsSession, view: AppsView, app: AppInfo): TableItem.Row {
    val server = view.choices.labelFor(app)
    val muted = Look.Foreground(theme.onSurfaceVariant)
    val channel = listOfNotNull(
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
        onActivate = { session.choose(app) },
        onInput = { input -> rowInput(session, app, input) },
        details = { app.path ?: app.packageName }
    )
}

internal fun appKey(app: AppInfo) = "app.${app.packageName}"

private fun rowInput(session: AppsSession, app: AppInfo, input: TuiInput): Boolean {
    val char = (input as? TuiInput.Typed)?.shortcut
    ChannelKey.of(char)?.let {
        session.setChannel(it.type, app)
        return true
    }
    RowKey.of(char)?.let {
        it.act(session, app)
        return true
    }
    return false
}


