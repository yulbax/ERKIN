package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.vpn.mihomo.SystemDns
import org.junit.Assert.assertEquals
import org.junit.Test

class MacSystemDnsTest {
    private fun configuration(vararg main: String, scoped: String) =
        (listOf("DNS configuration", "", "resolver #1") + main.mapIndexed { index, server -> "  nameserver[$index] : $server" } +
            listOf("", "DNS configuration (for scoped queries)", "", "resolver #1", "  nameserver[0] : $scoped")).joinToString("\n")

    @Test
    fun theRouterResolverServesDirectDns() {
        assertEquals(SystemDns.Server("192.168.64.1"), MacSystemDns.fromScutil(configuration("fe80::1%en0", "192.168.64.1", scoped = "10.0.0.1")))
    }

    @Test
    fun theTunnelResolverAndPublicServersAreIgnored() {
        assertEquals(SystemDns.Unknown, MacSystemDns.fromScutil(configuration("198.18.0.2", "1.1.1.1", scoped = "192.168.64.1")))
    }
}
