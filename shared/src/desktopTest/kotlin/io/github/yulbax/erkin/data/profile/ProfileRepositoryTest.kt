package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.vpn.ruleOf
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.assign
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.data.running
import io.github.yulbax.erkin.data.server.AddTarget
import io.github.yulbax.erkin.data.server.FetchedSubscription
import io.github.yulbax.erkin.data.server.GroupTarget
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.SubscriptionServerSource
import io.github.yulbax.erkin.data.testDatabase
import io.github.yulbax.erkin.data.testProfiles
import io.github.yulbax.erkin.data.testServers
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileRepositoryTest {
    private val database = testDatabase()
    private val feed = Feed()
    private val servers = testServers(database, feed)
    private val profiles = testProfiles(database)
    private val rules = RoutingRuleRepository(database)

    @After
    fun close() = database.close()

    @Test
    fun aNewProfileStartsAsACopyAndThenChangesOnItsOwn() = runBlocking {
        val home = active()
        profiles.updateNetwork(home) { it.copy(mtu = 1400) }
        profiles.setByeDpiArgs(home, "-o1")
        database.assign(bank(ConnectionType.DIRECT))
        rules.add(home, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.DIRECT))

        val work = requireNotNull(profiles.create(home, "  Work  "))

        val copy = profiles.active()
        assertEquals(work, copy.id)
        assertEquals("Work", copy.name)
        assertNotEquals(profile(home).uid, copy.uid)
        assertEquals(profile(home).copy(id = work, uid = copy.uid, name = "Work", active = true, rules = copy.rules), copy)
        assertEquals(listOf("ru"), copy.rules.map { it.rule.conditions.single().value })

        database.assign(bank(ConnectionType.BYEDPI))
        rules.add(work, ruleOf(RuleMatch.DOMAIN_SUFFIX, "by", RuleTarget.DIRECT))
        profiles.updateNetwork(work) { it.copy(mtu = 1280) }
        profiles.activate(home)

        val original = profiles.active()
        assertEquals(1400, original.network.mtu)
        assertEquals(mapOf("org.bank" to Channel(ConnectionType.DIRECT)), original.channels)
        assertEquals(listOf("ru"), original.rules.map { it.rule.conditions.single().value })
    }

    @Test
    fun eachProfileRunsItsOwnServer() = runBlocking {
        val first = server("a")
        val second = server("b")
        val home = active()
        servers.select(home, first)
        val work = requireNotNull(profiles.create(home, "Work"))
        servers.select(work, second)

        profiles.activate(home)
        assertEquals(MainServer.Single(first), database.running())

        profiles.activate(work)
        assertEquals(MainServer.Single(second), database.running())
    }

    @Test
    fun switchingThereAndBackKeepsTheWholeGroup() = runBlocking {
        val group = database.serverGroupDao().insert(ServerGroupEntity(name = "Group"))
        server("a", group)
        val second = server("b", group)
        val home = active()
        servers.selectWholeGroup(home, group)
        val work = requireNotNull(profiles.create(home, "Work"))
        servers.select(work, second)
        assertEquals(second.id, database.running().server?.id)

        profiles.activate(home)

        assertEquals(group, (database.running() as MainServer.Whole).group.id)
        profiles.activate(work)
        assertEquals(second.id, (database.running() as MainServer.Single).server.id)
    }

    @Test
    fun aDeletedServerHandsItsProfilesOverToItsGroup() = runBlocking {
        val own = server("own")
        val group = database.serverGroupDao().insert(ServerGroupEntity(name = "Office"))
        val office = server("office", group)
        val spare = server("spare", group)
        val work = active()
        servers.select(work, office)
        database.assign(bank(ConnectionType.VPN, office.id))
        val home = requireNotNull(profiles.create(work, "Home"))
        servers.select(home, own)

        servers.delete(listOf(office))

        assertEquals(MainRoute.Server(spare.id), profile(work).main)
        assertEquals(MainRoute.Server(own.id), profile(home).main)
        assertEquals(setOf(Channel(ConnectionType.VPN)), profiles.all().flatMap { it.channels.values }.toSet())
    }

    @Test
    fun aServerThatLeavesTheSubscriptionIsReplacedWithinItInEveryOtherProfile() = runBlocking {
        feed.links = listOf(link("office"), link("spare"))
        servers.add(SUBSCRIPTION, null, AddTarget.Main("Group"))
        val own = server("own")
        val work = active()
        servers.select(work, named("office"))
        val home = requireNotNull(profiles.create(work, "Home"))
        servers.select(home, own)
        feed.links = listOf(link("spare"))

        servers.refreshSubscription(requireNotNull(named("office").groupId))

        assertEquals(MainRoute.Server(named("spare").id), profile(work).main)
        assertEquals(MainRoute.Server(own.id), profile(home).main)
    }

    @Test
    fun aHiddenServerIsReplacedInEveryProfileAndAWholeGroupIsLeftAlone() = runBlocking {
        val group = database.serverGroupDao().insert(ServerGroupEntity(url = SUBSCRIPTION))
        val first = server("a", group)
        val second = server("b", group)
        server("c", group)
        val home = active()
        servers.select(home, first)
        val work = requireNotNull(profiles.create(home, "Work"))
        servers.selectWholeGroup(work, group)

        servers.setHidden(listOf(first.id), true)

        assertEquals(MainRoute.Server(second.id), profile(home).main)
        assertEquals(MainRoute.WholeGroup(group), profile(work).main)
    }

    @Test
    fun aDissolvedGroupLeavesItsLastServerRunning() = runBlocking {
        val group = database.serverGroupDao().insert(ServerGroupEntity(name = "Group"))
        server("a", group)
        val second = server("b", group)
        val home = active()
        servers.select(home, second)
        servers.selectWholeGroup(home, group)

        servers.dissolveGroup(group)

        assertEquals(MainRoute.Server(second.id), profile(home).main)
        assertNull(database.serverGroupDao().get(group))
    }

    @Test
    fun movingTheRunningServerIntoAGroupKeepsItRunning() = runBlocking {
        val group = database.serverGroupDao().insert(ServerGroupEntity(name = "Group"))
        server("a", group)
        val own = server("own")
        servers.select(active(), own)

        servers.moveToGroup(listOf(own.id), GroupTarget.Existing(group))

        assertEquals(own.id, database.running().server?.id)
        assertEquals(own.id, database.serverGroupDao().get(group)?.currentId)
    }

    @Test
    fun goingBackToTheMainServerChangesOnlyTheGivenProfile() = runBlocking {
        val server = server("bound")
        val home = active()
        servers.select(home, server)
        database.assign(bank(ConnectionType.VPN, server.id))
        rules.add(home, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, server.id))
        val work = requireNotNull(profiles.create(home, "Work"))

        profiles.replaceServer(work, from = server.id, to = null)

        assertEquals(Channel(ConnectionType.VPN), profile(work).channels["org.bank"])
        assertEquals(listOf(null), profile(work).rules.map { it.rule.serverId })
        assertEquals(Channel(ConnectionType.VPN, server.id), profile(home).channels["org.bank"])
        assertEquals(listOf(server.id), profile(home).rules.map { it.rule.serverId })
        assertEquals(MainRoute.Server(server.id), profile(work).main)
    }

    @Test
    fun replacingAServerMovesItsAppsAndRulesInTheGivenProfileOnly() = runBlocking {
        val old = server("old")
        val new = server("new")
        val home = active()
        database.assign(bank(ConnectionType.VPN, old.id))
        rules.add(home, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, old.id))
        rules.add(home, ruleOf(RuleMatch.DOMAIN_SUFFIX, "by", RuleTarget.VPN))
        val work = requireNotNull(profiles.create(home, "Work"))

        profiles.replaceServer(work, from = old.id, to = new.id)

        assertEquals(Channel(ConnectionType.VPN, new.id), profile(work).channels["org.bank"])
        assertEquals(listOf(new.id, null), profile(work).rules.map { it.rule.serverId })
        assertEquals(Channel(ConnectionType.VPN, old.id), profile(home).channels["org.bank"])
        assertEquals(listOf(old.id, null), profile(home).rules.map { it.rule.serverId })
    }

    @Test
    fun aServerIsNotReplacedWithOneThatIsGone() = runBlocking {
        val old = server("old")
        val home = active()
        database.assign(bank(ConnectionType.VPN, old.id))

        profiles.replaceServer(home, from = old.id, to = 999)

        assertEquals(Channel(ConnectionType.VPN, old.id), profile(home).channels["org.bank"])
    }

    @Test
    fun rulesOfASetAreFoundInEveryProfile() = runBlocking {
        val home = active()
        rules.add(home, ruleOf(RuleMatch.RULE_SET, RULE_SET, RuleTarget.BLOCK))
        val work = requireNotNull(profiles.create(home, "Work"))
        rules.delete(profile(work).rules.map { it.id })
        rules.add(work, ruleOf(RuleMatch.DOMAIN, "a.example", RuleTarget.DIRECT))
        rules.add(work, RoutingRule(listOf(RuleCondition(RuleMatch.RULE_SET, RULE_SET), RuleCondition(RuleMatch.COUNTRY, "NL")), RuleTarget.VPN))

        assertEquals(profile(home).rules + profile(work).rules.drop(1), rules.byRuleSet.first().getValue(RULE_SET))
        rules.dropCondition(RuleCondition(RuleMatch.RULE_SET, RULE_SET))

        assertEquals(emptyList<SavedRule>(), profile(home).rules)
        assertEquals(listOf("a.example", "NL"), profile(work).rules.map { it.rule.conditions.single().value })
    }

    @Test
    fun aRuleKeepsItsConditionsInOrderAndACopiedProfileGetsItsOwn() = runBlocking {
        val home = active()
        val conditions = listOf(RuleCondition(RuleMatch.DOMAIN_SUFFIX, "ru"), RuleCondition(RuleMatch.COUNTRY, "NL"), RuleCondition(RuleMatch.DOMAIN_SUFFIX, "by"))
        assertTrue(rules.add(home, RoutingRule(conditions + conditions.first(), RuleTarget.DIRECT)))
        assertFalse(rules.add(home, RoutingRule(emptyList(), RuleTarget.DIRECT)))
        assertFalse(rules.add(home, RoutingRule(conditions + RuleCondition(RuleMatch.COUNTRY, "nowhere"), RuleTarget.DIRECT)))

        val work = requireNotNull(profiles.create(home, "Work"))
        rules.update(profile(work).rules.single().id, RoutingRule(conditions.reversed(), RuleTarget.BLOCK))

        assertEquals(listOf(RoutingRule(conditions, RuleTarget.DIRECT)), profile(home).rules.map { it.rule })
        assertEquals(listOf(RoutingRule(conditions.reversed(), RuleTarget.BLOCK)), profile(work).rules.map { it.rule })
    }

    @Test
    fun onlyAnInactiveProfileCanBeDeletedAndItTakesItsRoutesAndRules() = runBlocking {
        val home = active()
        val work = requireNotNull(profiles.create(home, "Work"))
        database.assign(bank(ConnectionType.DIRECT))
        rules.add(work, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.DIRECT))

        assertFalse(profiles.delete(work))
        profiles.activate(home)
        assertTrue(profiles.delete(work))

        assertEquals(listOf(home), profiles.all().map { it.id })
        assertEquals(emptyList<Any>(), database.routingRuleDao().observeOfType(RuleMatch.DOMAIN_SUFFIX.wire).first())
    }

    @Test
    fun activatingAProfileThatIsGoneChangesNothing() = runBlocking {
        val home = active()

        profiles.activate(ProfileId(99))

        assertEquals(home, active())
    }

    @Test
    fun aNameMustNotBeBlankOrTooLong() = runBlocking {
        val home = active()

        assertNull(profiles.create(home, "   "))
        assertNull(profiles.create(home, "x".repeat(Profile.MAX_NAME_LENGTH + 1)))
        profiles.rename(home, "")
        assertEquals("", profile(home).name)
        profiles.rename(home, " Home ")
        assertEquals("Home", profile(home).name)
    }

    @Test
    fun everyStatementOnProfileRowsNamesItsProfile() {
        val sources = listOf("profile/ProfileDao.kt", "rules/RoutingRuleDao.kt", "AppDao.kt")
            .map { File("src/commonMain/kotlin/io/github/yulbax/erkin/data/$it").readText() }
        val writes = sources.flatMap { STATEMENT.findAll(it).map { match -> match.value }.toList() }
            .filter { it.contains(Regex("(INSERT INTO|UPDATE|DELETE FROM) (app_routes|routing_rules)")) }

        assertTrue(writes.isNotEmpty())
        assertEquals(emptyList<String>(), writes.filterNot { ":profileId" in it || "WHERE id = :id" in it || "WHERE id IN (:ids)" in it })
    }

    private suspend fun active(): ProfileId = profiles.active().id

    private suspend fun profile(id: ProfileId): Profile = profiles.all().single { it.id == id }

    private suspend fun named(name: String): ServerEntity = database.serverDao().getAll().first { it.name == name }

    private suspend fun server(host: String, group: Long? = null): ServerEntity {
        val parsed = requireNotNull(LinkParser.parse(link(host)))
        val id = database.serverDao().append(
            ServerEntity(name = host, type = parsed.protocol.wire, link = link(host), outboundJson = parsed.proxyJson(), groupId = group)
        )
        servers.settle()
        return database.serverDao().getAll().single { it.id == id }
    }

    private fun bank(channel: ConnectionType, server: Long? = null) = App("org.bank", "Bank", isSystemApp = false, channel, serverId = server)

    private fun link(host: String) = "vless://11111110-1111-1111-1111-111111111111@$host.example:443?security=tls&sni=$host.example#$host"

    private class Feed : SubscriptionServerSource {
        var links = emptyList<String>()
        override suspend fun fetch(url: String) = FetchedSubscription(links.mapNotNull(LinkParser::parse))
    }

    private companion object {
        const val SUBSCRIPTION = "https://sub.example/list"
        const val RULE_SET = "https://lists.example/ads.txt"
        val STATEMENT = Regex("""@Query\((?s:.*?)\)\n    (suspend )?fun""")
    }
}
