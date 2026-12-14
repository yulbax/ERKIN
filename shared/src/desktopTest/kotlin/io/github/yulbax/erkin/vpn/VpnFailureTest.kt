package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ProxyChain
import org.junit.Assert.assertEquals
import org.junit.Test

class VpnFailureTest {

    @Test
    fun startingWithoutServersOrAppsReportsWhatIsMissing() {
        assertEquals(VpnFailure.NoServers, failureOf(sessionInputs(listOf(App("org.vpn", "Vpn", false, ConnectionType.VPN)))))
        val server = ServerEntity(id = 1, name = "a")
        assertEquals(VpnFailure.NoRoutedApps, failureOf(sessionInputs(listOf(App("org.bank", "Bank", false, ConnectionType.BYPASS)), listOf(server))))
        assertEquals(VpnFailure.NoServerSelected, failureOf(sessionInputs(servers = listOf(server), main = null)))
    }

    @Test
    fun aChainWhoseServerIsGoneIsNamedInTheFailure() {
        val chain = ServerEntity(id = 9, name = "Home", type = ProxyChain.TYPE, outboundJson = ProxyChain(ChainEntry.Server(5), 6).encode())
        val apps = listOf(App("org.vpn", "Vpn", false, ConnectionType.VPN))

        assertEquals(VpnFailure.ChainServerRemoved("Home"), failureOf(sessionInputs(apps, listOf(chain))))
    }

    @Test
    fun foreignErrorsKeepTheirTextAndTheKernelModulesMarkerIsRecognised() {
        assertEquals(VpnFailure.ProcessLookupUnavailable, VpnFailure.of(IllegalStateException("start: ${VpnFailure.PROCESS_LOOKUP_UNAVAILABLE}")))
        assertEquals(VpnFailure.Other("dial tcp: timeout"), VpnFailure.of(RuntimeException("dial tcp: timeout")))
        assertEquals(VpnFailure.TunUnavailable, VpnFailure.of(VpnFailureException(VpnFailure.TunUnavailable)))
    }

    private fun failureOf(inputs: SessionInputs): VpnFailure =
        VpnFailure.of(runCatching { EngineConfigComposer.compose(inputs, "own", 1080) }.exceptionOrNull() ?: error("compose should fail"))
}
