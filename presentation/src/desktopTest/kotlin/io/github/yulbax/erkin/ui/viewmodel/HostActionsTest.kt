package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.vpn.ProxyRef
import io.github.yulbax.erkin.vpn.connections.AddressActivity
import io.github.yulbax.erkin.vpn.connections.AppActivity
import io.github.yulbax.erkin.vpn.connections.ConnectionLedger
import io.github.yulbax.erkin.vpn.connections.ConnectionRoute
import io.github.yulbax.erkin.vpn.connections.HostActivity
import io.github.yulbax.erkin.vpn.connections.RouteOrigin
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostActionsTest {

    @Test
    fun aSiteWithOneAddressOffersRulesForBothAndCopiesTheAddress() {
        val host = host("cdn.example.com", address("93.184.216.34"))

        assertEquals(
            listOf(
                HostAction.AddRule(RuleScope.Address("93.184.216.34")),
                HostAction.AddRule(RuleScope.Site("cdn.example.com")),
                HostAction.CopyAddress("93.184.216.34")
            ),
            HostActions.of(host, rules = true)
        )
    }

    @Test
    fun aSiteWithManyAddressesCopiesItsNameAndTheServiceNeverOffersRules() {
        val host = host("example.com", address("1.1.1.1"), address("1.0.0.1"))

        assertEquals(listOf(HostAction.AddRule(RuleScope.Site("example.com")), HostAction.CopySite("example.com")), HostActions.of(host, rules = true))
        assertEquals(listOf(HostAction.CopySite("example.com")), HostActions.of(host, rules = false))
        assertEquals(listOf(HostAction.CopyAddress("1.0.0.1")), HostActions.of(address("1.0.0.1"), rules = false))
    }

    @Test
    fun aBareAddressIsNotOfferedAsASite() {
        val host = host("1.1.1.1", address("1.1.1.1"))

        assertEquals(listOf(HostAction.AddRule(RuleScope.Address("1.1.1.1")), HostAction.CopyAddress("1.1.1.1")), HostActions.of(host, rules = true))
    }

    @Test
    fun aRuleDraftKeepsTheChannelAndServerTheHostWentThrough() {
        val viaServer = host("example.com", route = ConnectionRoute(ConnectionType.VPN, ProxyRef.Server(7)))
        val blocked = host("ads.example.com", route = ConnectionRoute.BLOCKED)

        assertEquals(
            RoutingRule(listOf(RuleCondition(RuleMatch.DOMAIN_SUFFIX, "example.com")), RuleTarget.VPN, serverId = 7, app = "firefox"),
            HostActions.ruleDraft(viaServer, RuleScope.Site("example.com"), app("firefox"))
        )
        assertEquals(
            RoutingRule(listOf(RuleCondition(RuleMatch.IP_CIDR, "10.0.0.1")), RuleTarget.DIRECT, app = "firefox"),
            HostActions.ruleDraft(blocked, RuleScope.Address("10.0.0.1"), app("firefox"))
        )
        assertEquals(RuleMatch.DOMAIN, HostActions.ruleDraft(blocked, RuleScope.Address("ads.example.com"), app("firefox")).conditions.single().match)
    }

    @Test
    fun trafficAddsUpPerChannelAcrossApps() {
        val first = app("a", host("one", route = ConnectionRoute(ConnectionType.VPN), down = 100), host("two", route = ConnectionRoute(ConnectionType.DIRECT), down = 5))
        val second = app("b", host("three", route = ConnectionRoute(ConnectionType.VPN), down = 20))

        assertEquals(mapOf(ConnectionType.VPN to 120L, ConnectionType.DIRECT to 5L), listOf(first, second).totalTraffic())
    }

    @Test
    fun anUnknownAppGetsRulesForAllAppsAndErkinGetsNone() {
        val host = host("example.com", address("93.184.216.34"))

        assertEquals(RuleReach.THIS_APP, app("firefox").ruleReach)
        assertEquals(RuleReach.ALL_APPS, app("").ruleReach)
        assertEquals(RuleReach.NONE, app(ConnectionLedger.SERVICE_APP).ruleReach)
        assertNull(HostActions.ruleDraft(host, RuleScope.Site("example.com"), app("")).app)
    }

    private fun address(name: String) = AddressActivity(name, active = 1, connections = 1, up = 0, down = 0, lastSeen = 0)

    private fun host(name: String, vararg addresses: AddressActivity, route: ConnectionRoute = ConnectionRoute(ConnectionType.DIRECT), down: Long = 0) =
        HostActivity(name, route, RouteOrigin.APP_CHANNEL, null, active = 1, connections = 1, attempts = 0, up = 0, down = down, lastSeen = 0, addresses = addresses.toList())

    private fun app(id: String, vararg hosts: HostActivity) =
        ConnectionApp(id, id, null, null, null, null, AppActivity(id, "", hosts.toList()))
}
