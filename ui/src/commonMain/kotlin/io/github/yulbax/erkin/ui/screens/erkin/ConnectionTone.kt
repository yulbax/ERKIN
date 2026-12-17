package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.apps.channelTint
import io.github.yulbax.erkin.ui.screens.apps.iconColor
import io.github.yulbax.erkin.ui.screens.apps.warningColor
import io.github.yulbax.erkin.ui.theme.ConnectedPaints
import io.github.yulbax.erkin.ui.theme.Paint
import io.github.yulbax.erkin.vpn.ConnectionStats
import io.github.yulbax.erkin.vpn.VpnState
import org.jetbrains.compose.resources.StringResource

internal class ToneColors(val card: Paint, val button: Paint)

internal enum class ConnectionTone {
    OFF,
    BUSY,
    ON,
    ERROR;

    val raised: Boolean get() = this == OFF

    fun colors(scheme: ColorScheme, dark: Boolean, connected: ConnectedPaints?): ToneColors {
        val accent = when (this) {
            OFF -> return ToneColors(
                Paint.solid(if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainerHighest, scheme.onSurfaceVariant),
                Paint.solid(Color.White, Color(0xFF1C1B1F))
            )
            BUSY -> warningColor(dark)
            ON -> connected?.let { return ToneColors(it.card, it.power) } ?: ConnectionType.VPN.iconColor(scheme, dark)
            ERROR -> ConnectionType.BLOCK.iconColor(scheme, dark)
        }
        val onAccent = if (dark) Color(0xFF1C1B1F) else Color.White
        return ToneColors(Paint.solid(channelTint(accent, dark).compositeOver(scheme.surface), scheme.onSurface), Paint.solid(accent, onAccent))
    }

    companion object {
        fun of(state: VpnState, connected: Boolean): ConnectionTone = when {
            state is VpnState.Error -> ERROR
            state.isBusy || state is VpnState.ChannelDown -> BUSY
            connected -> ON
            else -> OFF
        }
    }
}

enum class ChannelTone {
    OFF,
    WAITING,
    UP,
    BLOCKED;

    fun color(scheme: ColorScheme, dark: Boolean, off: Color): Color = when (this) {
        OFF -> off
        WAITING -> warningColor(dark)
        UP -> ConnectionType.VPN.iconColor(scheme, dark)
        BLOCKED -> ConnectionType.BLOCK.iconColor(scheme, dark)
    }

    companion object {
        fun vpn(stats: ConnectionStats, noServers: Boolean): ChannelTone = when {
            noServers || !stats.vpnActive -> OFF
            stats.vpnUp -> UP
            else -> WAITING
        }

        fun byedpi(stats: ConnectionStats): ChannelTone = when {
            !stats.byedpiActive -> OFF
            !stats.byedpiUp && !stats.byedpiChecking && stats.byedpiTotal > 0 && stats.byedpiReachable == 0 -> BLOCKED
            stats.byedpiUp -> UP
            else -> WAITING
        }
    }
}

internal val VpnState.spins: Boolean get() = isBusy && (this as? VpnState.LoadingRules)?.failed.isNullOrEmpty()

internal fun VpnState.title(): StringResource = when (this) {
    VpnState.Disconnected -> Res.string.vpn_disconnected
    VpnState.Connecting -> Res.string.vpn_connecting
    VpnState.Verifying -> Res.string.vpn_verifying
    is VpnState.LoadingRules -> if (failed.isEmpty()) Res.string.vpn_loading_rules else Res.string.vpn_rules_failed
    is VpnState.Connected -> Res.string.vpn_connected
    is VpnState.ChannelDown -> Res.string.vpn_server_down
    is VpnState.Error -> Res.string.vpn_not_connected
}
