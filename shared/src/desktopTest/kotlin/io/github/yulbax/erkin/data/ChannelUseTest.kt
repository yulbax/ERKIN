package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.profile.Channel
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelUseTest {
    private val none = RoutedApps.from(emptyMap())

    @Test
    fun aFreshInstallWhereNewAppsGoThroughTheVpnCanConnect() {
        assertEquals(ChannelUse(any = true, vpn = true, byeDpi = false, withoutServer = false), ChannelUse.of(none, ConnectionType.VPN))
    }

    @Test
    fun newAppsOnByeDpiRunWithoutAServer() {
        assertEquals(ChannelUse(any = true, vpn = false, byeDpi = true, withoutServer = true), ChannelUse.of(none, ConnectionType.BYEDPI))
    }

    @Test
    fun newAppsGoingStraightOutGiveNothingToConnect() {
        assertEquals(ChannelUse(any = false, vpn = false, byeDpi = false, withoutServer = false), ChannelUse.of(none, ConnectionType.DIRECT))
    }

    @Test
    fun savedAppsCountWhateverTheNewAppsChannel() {
        val routed = RoutedApps.from(mapOf("org.example" to Channel(ConnectionType.VPN)))
        assertEquals(ChannelUse(any = true, vpn = true, byeDpi = false, withoutServer = false), ChannelUse.of(routed, ConnectionType.DIRECT))
    }
}
