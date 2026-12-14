package io.github.yulbax.erkin.cli.screens.apps

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.CurrentServer

private val theme get() = Theme.current

internal fun TuiFrame.appsOverlays(session: AppsSession, view: AppsView) {
    session.serverDialog?.let { serverOverlay(session, view, it) }
    if (session.routingHint) routingOverlay(session)
}

private fun TuiFrame.serverOverlay(session: AppsSession, view: AppsView, open: ServerDialog) {
    val target = open.target
    val current = (target as? ServerTarget.One)?.let { view.choices.current(it.app) } ?: CurrentServer.None
    val subtitle = when (target) {
        is ServerTarget.One -> target.app.name
        ServerTarget.Selection -> Tr(Text.servers_selected, view.marked.size)
    }
    serverPickerDialog(open.pick, view.choices, current, subtitle, { session.serverDialog = null }) { serverId -> session.pickServer(target, serverId) }
}

private fun TuiFrame.routingOverlay(session: AppsSession) {
    val close = session::hideRouting
    dialog("routing", Tr(Text.apps_hint_title), close, confirm = Tr(Text.got_it) to close) {
        ChannelKey.entries.map { it.type }.forEach { type ->
            text(Tr(type.label), Look.Bold, Look.Foreground(type.color()))
            note(Tr(type.hint), Look.Foreground(theme.onSurfaceVariant))
        }
    }
}
