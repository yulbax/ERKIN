package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.screens.rules.pendingRulesText
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.progressCells
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.ServersUiState
import io.github.yulbax.erkin.vpn.HealthChannel
import io.github.yulbax.erkin.vpn.VpnState

private val theme get() = Theme.current

private enum class StatusTone {
    OFF,
    BUSY,
    ON,
    ERROR;

    fun color(): UInt = when (this) {
        OFF -> theme.outline
        BUSY -> theme.warning
        ON -> theme.accent(ConnectionType.VPN) ?: theme.primary
        ERROR -> theme.accent(ConnectionType.BLOCK) ?: theme.error
    }

    companion object {
        fun of(state: VpnState): StatusTone = when {
            state is VpnState.Error -> ERROR
            state.isBusy || state is VpnState.ChannelDown -> BUSY
            state.isActive -> ON
            else -> OFF
        }
    }
}

internal class ConnectionStatus(private val models: TuiModels) {
    val isOn: Boolean get() = models.connection.state.value.let { it != VpnState.Disconnected && it !is VpnState.Error }

    fun toggle(): String? {
        val connection = models.connection
        val state = connection.state.value
        if (state == VpnState.Connecting) return null
        if (state.isActive) {
            connection.stopVpn()
            return null
        }
        val ui = connection.uiState.value
        val servers = models.servers.uiState.value
        return when {
            ui.runsWithoutServer -> null
            servers.selected == null -> Tr(Text.error_no_server_selected)
            !ui.hasRoutedApps -> Tr(Text.connection_no_routed_apps)
            else -> null
        } ?: run {
            connection.startVpn()
            null
        }
    }
}

internal enum class SpeedLayout { LINE, COLUMN }

internal class Throughput(val downlink: Long, val uplink: Long)

internal fun TuiModels.throughput(): Throughput? {
    val stats = connection.stats.value
    return Throughput(stats.downlink, stats.uplink).takeIf { connection.state.value.isActive && (stats.vpnUp || stats.byedpiUp) }
}

internal fun TuiFrame.statusLine(models: TuiModels, throughput: Throughput?, layout: SpeedLayout) {
    val state = models.connection.state.value
    val server = models.servers.uiState.value.takeIf { models.connection.uiState.value.hasVpnApps }?.mainServerLabel()
    val brand = " ${Tr(Text.erkin)} "
    val title = " ${state.title()}"
    val running = state != VpnState.Disconnected && state !is VpnState.Error
    val channels = if (running) channelStates(models) else emptyList()
    val detail = state.detail(server, models.connection.stats.value.loadingRules)
    val reserved = if (throughput != null && layout == SpeedLayout.COLUMN) RATE_BLOCK_WIDTH else 0
    var room = size.columns - brand.length - title.length - MIN_GAP - channels.sumOf { it.width } - reserved
    val shownDetail = detail?.takeIf { it.length + DETAIL_SEPARATOR.length <= room }?.also { room -= it.length + DETAIL_SEPARATOR.length }
    val loading = models.connection.stats.value.rulesProgress
        ?.takeIf { state is VpnState.LoadingRules && state.failed.isEmpty() && LOADING_BAR_WIDTH + 1 <= room }
        ?.also { room -= LOADING_BAR_WIDTH + 1 }
    val shownSpeed = throughput?.takeIf { layout == SpeedLayout.COLUMN || 2 * RATE_BLOCK_WIDTH <= room }
    val blocks = theme.statusBlocks
    row(Look.Background(theme.surfaceContainer)) {
        text(brand, Look.Foreground(theme.primary), Look.Background(blocks.first()), Look.Bold)
        text(title, Look.Foreground(StatusTone.of(state).color()), Look.Bold)
        shownDetail?.let {
            text(DETAIL_SEPARATOR, Look.Foreground(theme.outline))
            text(it)
        }
        loading?.let {
            text(" ")
            progressCells(it.toDouble(), theme.primary, LOADING_BAR_WIDTH)
        }
        filler()
        channels.forEachIndexed { index, channel -> channelChip(channel, blocks[index.coerceAtMost(blocks.lastIndex)]) }
        shownSpeed?.let {
            if (layout == SpeedLayout.LINE) rateBlock(DOWNLINK, it.downlink)
            rateBlock(UPLINK, it.uplink)
        }
    }
}

internal fun TuiFrame.downlinkBlock(throughput: Throughput) = rateBlock(DOWNLINK, throughput.downlink)

private fun TuiFrame.rateBlock(arrow: String, rate: Long) {
    val background = Look.Background(theme.statusBlocks.last())
    text(" $arrow ", Look.Foreground(theme.outline), background)
    text("${formatRate(rate).padStart(RATE_WIDTH)} ", Look.Foreground(theme.onSurface), background)
}

internal fun ServersUiState.mainServerLabel(): String? = selected?.let { server ->
    tree.wholeGroup?.let { wholeGroupName(it.displayName) } ?: serverName(server.name)
}

private fun VpnState.title(): String = Tr(
    when (this) {
        VpnState.Disconnected -> Text.vpn_disconnected
        VpnState.Connecting -> Text.vpn_connecting
        VpnState.Verifying -> Text.vpn_verifying
        is VpnState.LoadingRules -> if (failed.isEmpty()) Text.vpn_loading_rules else Text.vpn_rules_failed
        is VpnState.Connected -> Text.vpn_connected
        is VpnState.ChannelDown -> Text.vpn_server_down
        is VpnState.Error -> Text.vpn_not_connected
    }
)

private fun VpnState.detail(server: String?, loadingRules: Boolean): String? = when (this) {
    VpnState.Disconnected -> server
    is VpnState.Connected -> if (loadingRules) Tr(Text.vpn_loading_rules_progress) else server
    is VpnState.LoadingRules ->
        if (failed.isEmpty()) Tr(Text.vpn_loading_rules_hint) else "${pendingRulesText(failed)}$DETAIL_SEPARATOR${Tr(Text.vpn_rules_failed_hint)}"
    VpnState.Connecting -> Tr(Text.vpn_establishing_tunnel)
    VpnState.Verifying -> Tr(Text.vpn_checking_connectivity)
    is VpnState.ChannelDown -> Tr(
        when (channel) {
            HealthChannel.VPN -> Text.vpn_server_down_hint
            HealthChannel.BYEDPI -> Text.byedpi_down_hint
        }
    )
    is VpnState.Error -> failure.text()
}

private const val RATE_WIDTH = 9
private const val LOADING_BAR_WIDTH = 12
private const val DOWNLINK = "↓"
private const val UPLINK = "↑"
internal const val RATE_BLOCK_WIDTH = RATE_WIDTH + 4
private const val DETAIL_SEPARATOR = " · "
private const val MIN_GAP = 2
