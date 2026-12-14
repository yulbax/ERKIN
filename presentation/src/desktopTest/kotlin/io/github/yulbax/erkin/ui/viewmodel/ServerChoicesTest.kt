package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.server.ServerTree

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.vpn.ProxyRef
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerChoicesTest {

    private val entry = ServerEntity(id = 1, name = "Amazon")
    private val exit = ServerEntity(id = 2, name = "Финляндия")
    private val chain = ServerEntity(id = 9, name = "Дом", type = ProxyChain.TYPE, outboundJson = ProxyChain(listOf(ChainEntry.ByeDpi, ChainEntry.Server(1)), 2).encode())
    private val choices = ServerChoices(ServerTree(listOf(entry, exit, chain)), unreachable = setOf(1L))

    @Test
    fun aChainIsNamedAfterItsExitEverywhere() {
        assertEquals(ServerLabel("Финляндия", isChain = true), choices.labelOf(ProxyRef.Server(9)))
    }

    @Test
    fun aHopIsNamedAfterItsOwnServerAndKeepsItsWarning() {
        assertEquals(ServerLabel("Amazon", isChain = false, unreachable = true), choices.labelOf(ProxyRef.Hop(9, 1)))
        assertEquals(null, choices.labelOf(ProxyRef.Hop(9, 0)))
    }

    @Test
    fun aServerChosenOnPurposeIsShownByNameEvenWhileItIsTheMainOne() {
        val main = ServerEntity(id = 3, name = "Amsterdam")
        val withMain = ServerChoices(ServerTree(listOf(main, exit), route = MainRoute.Server(main.id)))

        assertEquals(CurrentServer.Bound(3), withMain.current(ConnectionType.VPN, 3))
        assertEquals(ServerLabel("Amsterdam", isChain = false), withMain.label(ConnectionType.VPN, 3))
        assertEquals(CurrentServer.Main, withMain.current(ConnectionType.VPN, null))
        assertEquals(null, withMain.label(ConnectionType.VPN, null))
    }
}
