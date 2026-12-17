package io.github.yulbax.erkin.ui.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import io.github.yulbax.erkin.data.Palette
import io.github.yulbax.erkin.data.ThemeMode
import io.github.yulbax.erkin.ui.components.loadText
import io.github.yulbax.erkin.ui.platform.dynamicColorScheme
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.erkin.ChannelTone
import io.github.yulbax.erkin.ui.screens.erkin.ConnectionTone
import io.github.yulbax.erkin.ui.screens.erkin.spins
import io.github.yulbax.erkin.ui.screens.erkin.title
import io.github.yulbax.erkin.ui.theme.erkinColorScheme
import io.github.yulbax.erkin.ui.theme.variant
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import io.github.yulbax.erkin.vpn.VpnState
import io.github.yulbax.erkin.vpn.VpnStateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

class WidgetColors(val card: Color, val content: Color, val button: Color, val onButton: Color, val vpn: Color, val byedpi: Color)

class WidgetLook(
    val title: String,
    val server: String?,
    val detail: String,
    val short: String,
    val toggle: String,
    val vpnName: String,
    val byedpiName: String,
    val spins: Boolean,
    val raised: Boolean,
    val light: WidgetColors,
    val dark: WidgetColors
)

data class WidgetInputs(
    val state: VpnState,
    val latencyMs: Int = 0,
    val server: String? = null,
    val palette: Palette = Palette.DEFAULT,
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val vpn: ChannelTone = ChannelTone.OFF,
    val byedpi: ChannelTone = ChannelTone.OFF
)

fun widgetInputs(states: VpnStateRepository, stored: StoredDataCache): Flow<WidgetInputs> =
    combine(states.state, states.stats, stored.current.filterNotNull()) { state, stats, data ->
        WidgetInputs(
            state = state,
            latencyMs = stats.vpnLatencyMs.takeIf { state is VpnState.Connected } ?: 0,
            server = data.tree.let { it.wholeGroup?.displayName ?: it.selected?.name },
            palette = data.settings.palette(),
            themeMode = data.settings.themeMode(),
            vpn = ChannelTone.vpn(stats, data.servers.isEmpty()),
            byedpi = ChannelTone.byedpi(stats)
        )
    }.distinctUntilChanged()

suspend fun WidgetInputs.look(context: Context): WidgetLook {
    val tone = ConnectionTone.of(state, state.isActive)
    fun colors(systemDark: Boolean): WidgetColors {
        val dark = themeMode.isDark(systemDark)
        val scheme = erkinColorScheme(dark, palette, dynamicColorScheme(context, dark))
        val colors = tone.colors(scheme, dark, palette.variant(dark)?.connected)
        val off = colors.card.content.copy(alpha = OFF_CHANNEL_ALPHA).compositeOver(colors.card.start)
        return WidgetColors(
            colors.card.start,
            colors.card.content,
            colors.button.start,
            colors.button.content,
            vpn.color(scheme, dark, off),
            byedpi.color(scheme, dark, off)
        )
    }
    val ping = latencyMs.takeIf { it > 0 }?.let { "$it ms" }
    val server = server?.ifEmpty { getString(Res.string.unnamed_server) }
    return WidgetLook(
        title = getString(state.title()),
        server = server,
        detail = when (state) {
            is VpnState.Error -> state.failure.loadText()
            VpnState.Disconnected -> server ?: getString(Res.string.vpn_tap_to_connect)
            else -> listOfNotNull(server, ping).joinToString(" · ")
        },
        short = ping ?: getString(state.short()),
        toggle = getString(Res.string.toggle_connection_cd),
        vpnName = getString(Res.string.connection_type_vpn),
        byedpiName = getString(Res.string.connection_type_byedpi),
        spins = state.spins,
        raised = tone.raised,
        light = colors(systemDark = false),
        dark = colors(systemDark = true)
    )
}

private const val OFF_CHANNEL_ALPHA = 0.38f

private fun VpnState.short(): StringResource = when (this) {
    VpnState.Disconnected -> Res.string.widget_off
    VpnState.Connecting, VpnState.Verifying, is VpnState.LoadingRules -> Res.string.widget_connecting
    is VpnState.Connected -> Res.string.widget_on
    is VpnState.ChannelDown -> Res.string.vpn_server_down
    is VpnState.Error -> Res.string.dialog_error
}
