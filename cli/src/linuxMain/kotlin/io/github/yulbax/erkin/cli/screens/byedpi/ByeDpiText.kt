package io.github.yulbax.erkin.cli.screens.byedpi

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.vpn.core.ByeDpiQuality
import io.github.yulbax.erkin.vpn.core.ByeDpiReachability
import io.github.yulbax.erkin.vpn.core.TestNetwork

private val theme get() = Theme.current

internal const val SCORE_WIDTH = 7

internal fun TestNetwork.label(): String = when (this) {
    TestNetwork.Wifi -> Tr(Text.network_wifi)
    TestNetwork.Ethernet -> Tr(Text.network_ethernet)
    is TestNetwork.Cellular -> listOf(Tr(Text.network_cellular), operator).filter { it.isNotBlank() }.joinToString(" · ")
    TestNetwork.Unknown -> Tr(Text.network_unknown)
}

internal fun ByeDpiQuality.color(): UInt = when (this) {
    ByeDpiQuality.GOOD -> theme.accent(ConnectionType.VPN) ?: theme.primary
    ByeDpiQuality.FAIR -> theme.warning
    ByeDpiQuality.POOR -> theme.error
}

internal fun ByeDpiReachability.text(): String = "$reachable/$total"
