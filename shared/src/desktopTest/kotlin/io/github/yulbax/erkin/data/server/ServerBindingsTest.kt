package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.Channel
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerBindingsTest {
    private val main = ServerEntity(id = 1, name = "Main")
    private val channels = mapOf(
        "follows" to Channel(ConnectionType.VPN),
        "onMain" to Channel(ConnectionType.VPN, 1),
        "bound" to Channel(ConnectionType.VPN, 2),
        "direct" to Channel(ConnectionType.DIRECT, 3)
    )

    @Test
    fun theRunningServerAndOtherChannelsBindNothing() {
        val bindings = ServerBindings.of(MainServer.Single(main), channels, listOf("a" to 4L, "b" to 1L, "c" to null)) { it.second }

        assertEquals(mapOf(2L to listOf("bound")), bindings.apps)
        assertEquals(mapOf(4L to listOf("a" to 4L)), bindings.rules)
        assertEquals(setOf(2L, 4L), bindings.serverIds)
    }

    @Test
    fun aMemberOfARunningGroupIsStillBound() {
        val bindings = ServerBindings.of(MainServer.Whole(ServerGroupEntity(id = 9), main), channels, emptyList<Long>()) { it }

        assertEquals(setOf(1L, 2L), bindings.serverIds)
    }
}
