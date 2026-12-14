package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.vpn.ExitCountry
import io.github.yulbax.erkin.vpn.core.GroupHealth
import io.github.yulbax.erkin.vpn.core.ProbeResult

private val theme get() = Theme.current

internal enum class Channel(val label: Text) {
    VPN(Text.connection_type_vpn),
    BYEDPI(Text.connection_type_byedpi)
}

internal enum class ChannelTone {
    OFF,
    WAITING,
    UP,
    BLOCKED;

    fun color(): UInt = when (this) {
        OFF -> theme.outline
        WAITING -> theme.warning
        UP -> theme.accent(ConnectionType.VPN) ?: theme.primary
        BLOCKED -> theme.accent(ConnectionType.BLOCK) ?: theme.error
    }
}

internal class ChannelState(
    val channel: Channel,
    val active: Boolean,
    val up: Boolean,
    val hasApps: Boolean,
    val noServers: Boolean = false,
    val latencyMs: Int = 0,
    val country: ExitCountry = ExitCountry.Unknown,
    val wholeGroup: Boolean = false,
    val groupHealth: GroupHealth? = null,
    val reachable: Int = 0,
    val total: Int = 0,
    val checking: Boolean = false
) {
    private val blocked = channel == Channel.BYEDPI && active && !up && !checking && total > 0 && reachable == 0

    val tone: ChannelTone = when {
        noServers || !active -> ChannelTone.OFF
        blocked -> ChannelTone.BLOCKED
        up -> ChannelTone.UP
        else -> ChannelTone.WAITING
    }

    val width: Int get() = Tr(channel.label).length + status.length + CHIP_PADDING

    val status: String = when {
        noServers -> Tr(Text.channel_status_no_servers)
        !active -> Tr(if (hasApps) Text.channel_status_off else Text.channel_status_no_apps)
        blocked -> score(reachable, total)
        !up -> WAITING_MARK
        wholeGroup -> groupHealth?.let { score(it.alive, it.total) } ?: WAITING_MARK
        channel == Channel.VPN && country == ExitCountry.Pending -> WAITING_MARK
        channel == Channel.BYEDPI -> when {
            total > 0 -> score(reachable, total)
            checking -> WAITING_MARK
            else -> Tr(Text.channel_status_choose_lists)
        }
        else -> listOfNotNull(ProbeResult.Answered(latencyMs).label(), (country as? ExitCountry.Known)?.code).joinToString(" ")
    }

    private fun score(good: Int, all: Int): String = "${good.toString().padStart(all.toString().length)}/$all"
}

internal fun channelStates(models: TuiModels): List<ChannelState> {
    val stats = models.connection.stats.value
    val ui = models.connection.uiState.value
    val servers = models.servers.uiState.value
    val vpn = ChannelState(
        channel = Channel.VPN,
        active = stats.vpnActive,
        up = stats.vpnUp,
        hasApps = ui.hasVpnApps,
        noServers = servers.noServers,
        latencyMs = stats.vpnLatencyMs,
        country = stats.vpnCountry,
        wholeGroup = servers.tree.wholeGroupOf(servers.selected) != null,
        groupHealth = stats.groupHealth
    )
    val byedpi = ChannelState(
        channel = Channel.BYEDPI,
        active = stats.byedpiActive,
        up = stats.byedpiUp,
        hasApps = ui.hasByedpiApps,
        reachable = stats.byedpiReachable,
        total = stats.byedpiTotal,
        checking = stats.byedpiChecking
    )
    return listOf(vpn, byedpi).filter { it.hasApps }
}

internal fun TuiFrame.channelChip(state: ChannelState, background: UInt) {
    text(" ${Tr(state.channel.label)} ", Look.Foreground(state.tone.color()), Look.Background(background), Look.Bold)
    text("${state.status} ", Look.Foreground(theme.onSurfaceVariant), Look.Background(background))
}

private const val CHIP_PADDING = 3
private const val WAITING_MARK = "···"
