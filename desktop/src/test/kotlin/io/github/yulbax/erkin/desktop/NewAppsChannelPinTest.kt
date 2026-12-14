package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.ConnectionType
import org.junit.Assert.assertEquals
import org.junit.Test

class NewAppsChannelPinTest {
    @Test
    fun aFreshInstallTakesThePlatformDefault() {
        assertEquals(ConnectionType.VPN, NewAppsChannelPin.channelFor(upgrading = false, ConnectionType.VPN))
    }

    @Test
    fun anUpgradeKeepsDirectThatEarlierVersionsUsed() {
        assertEquals(ConnectionType.DIRECT, NewAppsChannelPin.channelFor(upgrading = true, ConnectionType.VPN))
    }
}
