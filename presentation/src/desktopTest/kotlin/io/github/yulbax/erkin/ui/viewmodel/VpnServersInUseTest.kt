package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.AppEntity
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.RuleConditionEntity
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.data.rules.StoredRule
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerTree
import io.github.yulbax.erkin.vpn.ExitCountry
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.GroupHealth
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.ProbeFailure
import io.github.yulbax.erkin.vpn.core.ProbeResult
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VpnServersInUseTest {
    private val main = ServerEntity(id = 1, name = "Main", type = "vless")
    private val warp = ServerEntity(id = 2, name = "WARP", type = "wireguard")
    private val idle = ServerEntity(id = 3, name = "Idle", type = "vless")
    private val servers = listOf(main, warp, idle)
    private val known = listOf(app("telegram", "Telegram"), app("chrome", "Chrome"), app("bank", "Bank"), app("game", "Game"))

    @Test
    fun onlyBoundServersListTheirAppsAndRulesAndUnusedOnesAreLeftOut() {
        val inUse = inUse(
            channels = mapOf(
                "telegram" to Channel(ConnectionType.VPN, warp.id),
                "chrome" to Channel(ConnectionType.VPN),
                "bank" to Channel(ConnectionType.DIRECT, idle.id),
                "game" to Channel(ConnectionType.VPN, main.id)
            ),
            rules = listOf(rule(1, RuleTarget.VPN, warp.id), rule(2, RuleTarget.VPN), rule(3, RuleTarget.DIRECT, idle.id))
        )

        assertEquals(MainServerUse(main), inUse.main)
        assertEquals(listOf(warp), inUse.bound.map { it.server })
        assertEquals(listOf("Telegram"), inUse.bound.single().apps.map { it.name })
        assertEquals(listOf(1L), inUse.bound.single().rules.map { it.saved.id })
        assertEquals(listOf(main.id, warp.id), inUse.testable)
    }

    @Test
    fun anAppBoundToAMemberOfTheWholeGroupIsListedApart() {
        val member = main.copy(groupId = GROUP)
        val group = ServerGroupEntity(id = GROUP, name = "Group")
        val tree = ServerTree(listOf(member, warp.copy(groupId = GROUP)), mapOf(GROUP to group), MainRoute.WholeGroup(GROUP))
        val inUse = vpnServersInUse(profile(mapOf("chrome" to Channel(ConnectionType.VPN), "bank" to Channel(ConnectionType.VPN, member.id))), tree, known)
        val whole = requireNotNull(inUse.main)

        assertEquals(group, whole.wholeGroup)
        assertEquals(listOf("Bank"), inUse.bound.single().apps.map { it.name })
        assertEquals(listOf(member.id), inUse.testable)
        assertEquals(true, whole.responds(ServerChoices(tree), MainServerHealth(group = GroupHealth(1, 2))))
        assertEquals(false, whole.responds(ServerChoices(tree), MainServerHealth(group = GroupHealth(0, 2))))
    }

    @Test
    fun aBoundServerIsDownOnlyAfterItWasReportedUnreachableAndUntilItAnswers() {
        val inUse = VpnServersInUse(MainServerUse(main), listOf(BoundServerUse(warp)))
        fun choices(result: ProbeResult?, unreachable: Set<Long>) =
            ServerChoices(ServerTree(servers), unreachable, result?.let { mapOf(warp.id to it) }.orEmpty())
        val timedOut = ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT)

        assertNull(choices(timedOut, emptySet()).responds(warp.id))
        assertEquals(false, choices(timedOut, setOf(warp.id)).responds(warp.id))
        assertEquals(true, choices(ProbeResult.Answered(80), setOf(warp.id)).responds(warp.id))
        assertEquals(listOf(false, true, false), listOf(choices(timedOut, emptySet()), choices(timedOut, setOf(warp.id)), choices(ProbeResult.Answered(80), setOf(warp.id))).map(inUse::anyDown))
    }

    @Test
    fun theMainServerFollowsTheVpnChannel() {
        fun responds(result: ProbeResult?, up: Boolean) =
            MainServerUse(main).responds(ServerChoices(ServerTree(servers), results = result?.let { mapOf(main.id to it) }.orEmpty()), MainServerHealth(up = up))

        assertEquals(true, responds(ProbeResult.Answered(80), up = true))
        assertEquals(false, responds(ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT), up = false))
        assertEquals(false, responds(ProbeResult.LoginRejected, up = false))
        assertNull(responds(null, up = false))
        assertNull(responds(ProbeResult.Answered(80), up = false))
    }

    @Test
    fun theExitIsShownOnlyWhileTheChannelWorksAndHasOneServer() {
        val exit = ExitCountry.Known("NL", "203.0.113.47")
        val group = MainServerUse(main, ServerGroupEntity(id = GROUP, name = "Group"))
        fun health(mode: BalancerMode) = MainServerHealth(up = true, country = exit, balancerMode = mode)

        assertEquals(exit, MainServerUse(main).exit(health(BalancerMode.BY_SITE)))
        assertEquals(ExitCountry.Unknown, MainServerUse(main).exit(MainServerHealth(up = false, country = exit)))
        assertEquals(ExitCountry.Pending, MainServerUse(main).exit(MainServerHealth(up = false, country = ExitCountry.Pending)))
        assertEquals(listOf(BalancerMode.FASTEST, BalancerMode.IN_ORDER), BalancerMode.entries.filter { group.exit(health(it)) == exit })
    }

    @Test
    fun nothingIsInUseWithoutAMainServer() {
        assertEquals(VpnServersInUse(), vpnServersInUse(profile(emptyMap()), ServerTree(), known))
    }

    private fun inUse(
        channels: Map<String, Channel>,
        rules: List<SavedRule>
    ) = vpnServersInUse(profile(channels, rules), ServerTree(servers, emptyMap(), MainRoute.Server(main.id)), known)

    private fun profile(channels: Map<String, Channel>, rules: List<SavedRule> = emptyList()) =
        Profile(ProfileId(1), "uid", "", active = true, MainRoute.None, ConnectionType.DIRECT, channels, rules, byeDpiArgs = "", network = NetworkOptions.DEFAULT)

    private fun rule(id: Long, target: RuleTarget, serverId: Long? = null) =
        requireNotNull(
            StoredRule(
                RoutingRuleEntity(id = id, profileId = 1, target = target.wire, position = 0, serverId = serverId),
                listOf(RuleConditionEntity(ruleId = id, type = RuleMatch.DOMAIN_SUFFIX.wire, value = "r$id.example"))
            ).toSaved()
        )

    private fun app(id: String, name: String) = AppEntity(id, name, isSystemApp = false)

    private companion object {
        const val GROUP = 7L
    }
}
