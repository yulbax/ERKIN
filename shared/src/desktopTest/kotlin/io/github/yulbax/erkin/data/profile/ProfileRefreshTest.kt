package io.github.yulbax.erkin.data.profile

import androidx.room.Room
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.proxy.ClashRulesReader
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.proxy.ProxyProtocol
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.WholeGroup
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.io.Buffer
import kotlinx.io.writeString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import io.github.yulbax.erkin.vpn.core.BalancerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds

class ProfileRefreshTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: ProfileRepository
    private val log = RecordingLog()
    private val subscription = FakeSubscription()

    @Before
    fun setUp() {
        database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        repository = ProfileRepository(database, database.profileDao(), subscription, log)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun rebuildsDescriptorsStoredBeforeASchemaChange() = runBlocking {
        database.profileDao().insert(
            ProfileEntity(
                name = "Amnezia",
                type = ProxyProtocol.AMNEZIAWG.wire,
                link = AWG_CONFIG,
                outboundJson = STALE_DESCRIPTOR
            )
        )

        repository.refreshDescriptors()

        val stored = database.profileDao().getAll().single()
        val proxy = kotlinx.serialization.json.Json.parseToJsonElement(stored.outboundJson).jsonObject
        assertEquals("wireguard", proxy.getValue("type").jsonPrimitive.content)
        assertEquals(25, proxy.getValue("persistent-keepalive").jsonPrimitive.content.toInt())
        assertEquals("aPresharedKey=", proxy.getValue("pre-shared-key").jsonPrimitive.content)
        assertEquals(4, proxy.getValue("amnezia-wg-option").jsonObject.getValue("jc").jsonPrimitive.content.toInt())
    }

    @Test
    fun movesAPlainConfStoredAsAmneziaWgOverToWireGuard() = runBlocking {
        database.profileDao().insert(
            ProfileEntity(
                name = "Home",
                type = ProxyProtocol.AMNEZIAWG.wire,
                link = PLAIN_CONF,
                outboundJson = """{"type":"awg","address":["10.8.1.2/32"],"private_key":"aPrivateKey=","peers":[]}"""
            )
        )

        repository.refreshDescriptors()

        val stored = database.profileDao().getAll().single()
        assertEquals(ProxyProtocol.WIREGUARD.wire, stored.type)
        val proxy = kotlinx.serialization.json.Json.parseToJsonElement(stored.outboundJson).jsonObject
        assertEquals("wireguard", proxy.getValue("type").jsonPrimitive.content)
        assertFalse(proxy.containsKey("amnezia-wg-option"))
        assertEquals("Home", stored.name)
    }

    @Test
    fun aConfigFromAFileIsNamedAfterTheFile() = runBlocking {
        repository.add(AWG_CONFIG, fileName = "Home server.conf")

        assertEquals("Home server", database.profileDao().getAll().single().name)
    }

    @Test
    fun keepsUpToDateDescriptorsUntouched() = runBlocking {
        repository.add(AWG_CONFIG)
        val before = database.profileDao().getAll().single()

        repository.refreshDescriptors()

        assertEquals(before, database.profileDao().getAll().single())
    }

    @Test
    fun keepsProfilesReadableWhenTheStoredTypeIsUnknownToThisBuild() = runBlocking {
        database.profileDao().insert(
            ProfileEntity(
                name = "From a newer build",
                type = "quantumwg",
                link = "quantumwg://whatever",
                outboundJson = STALE_DESCRIPTOR
            )
        )

        val stored = database.profileDao().getAll().single()
        assertEquals("quantumwg", stored.type)
        assertNull(stored.protocol)

        repository.refreshDescriptors()

        assertEquals(stored, database.profileDao().getAll().single())
        assertTrue(log.warnings.single().contains("keep a stale descriptor"))
        assertTrue(repository.profileDiagnostics().single().contains("unknown to this build"))
    }

    @Test
    fun diagnosticsReportStaleAndFreshDescriptorsWithoutLeakingSecrets() = runBlocking {
        repository.add(AWG_CONFIG)
        database.profileDao().insert(
            ProfileEntity(name = "Stale", type = ProxyProtocol.AMNEZIAWG.wire, link = AWG_CONFIG, outboundJson = STALE_DESCRIPTOR)
        )

        val report = repository.profileDiagnostics()

        assertTrue(report.any { it.contains("fresh=true") })
        assertTrue(report.any { it.contains("fresh=false") })
        assertTrue(report.none { it.contains("aPrivateKey") || it.contains("vpn.example.com") })
    }


    @Test
    fun chainsAreServersThatFollowTheirHopsAndDisappearWithThem() = runBlocking {
        repository.add("vless://id@entry.example:443?security=tls#Entry")
        repository.add("vless://id@exit.example:443?security=tls#Exit")
        val (entry, exit) = database.profileDao().getAll()

        assertFalse(repository.saveChain(null, "", ProxyChain(ChainEntry.Server(exit.id), exit.id)))
        assertTrue(repository.saveChain(null, "", ProxyChain(ChainEntry.Server(entry.id), exit.id)))
        assertTrue(repository.saveChain(null, "Through ByeDPI", ProxyChain(ChainEntry.ByeDpi, exit.id)))
        val chains = database.profileDao().getAll().filter { it.kind is ServerKind.Chain }
        assertEquals(listOf("Entry → Exit", "Through ByeDPI"), chains.map { it.name })
        assertEquals(ProxyChain(ChainEntry.Server(entry.id), exit.id), (chains.first().kind as ServerKind.Chain).chain)

        repository.refreshDescriptors()
        assertEquals(chains, database.profileDao().getAll().filter { it.kind is ServerKind.Chain })

        val middle = repository.run {
            add("vless://id@middle.example:443?security=tls#Middle")
            database.profileDao().getAll().single { it.name == "Middle" }
        }
        assertTrue(repository.saveChain(null, "", ProxyChain(listOf(ChainEntry.ByeDpi, ChainEntry.Server(entry.id), ChainEntry.Server(middle.id)), exit.id)))
        assertEquals("ByeDPI → Entry → Middle → Exit", database.profileDao().getAll().last().name)
        repository.delete(listOf(middle))
        assertEquals(chains.map { it.name }, database.profileDao().getAll().filter { it.kind is ServerKind.Chain }.map { it.name })

        repository.delete(listOf(entry))
        assertEquals(listOf("Exit", "Through ByeDPI"), database.profileDao().getAll().map { it.name })
        repository.delete(listOf(exit))
        assertTrue(database.profileDao().getAll().isEmpty())
    }

    @Test
    fun deletingTheSelectedServerSelectsTheOneTheFirstRowShows() = runBlocking {
        repository.add(GROUP_LINKS, null, AddTarget.Main("Group"))
        repository.add("vless://id@solo.example:443?security=tls#Solo")
        val servers = database.profileDao().getAll().associateBy { it.name }
        repository.select(servers.getValue("Oslo"))
        repository.select(servers.getValue("Solo"))

        repository.delete(listOf(servers.getValue("Solo")))

        assertEquals("Oslo", database.profileDao().getSelected()?.name)
    }

    @Test
    fun deletingTheSelectedServerSelectsALoneServerThatStandsFirst() = runBlocking {
        repository.add("vless://id@first.example:443?security=tls#First")
        repository.add(GROUP_LINKS, null, AddTarget.Main("Group"))
        val servers = database.profileDao().getAll().associateBy { it.name }
        repository.select(servers.getValue("Oslo"))

        repository.delete(listOf(servers.getValue("Oslo")))

        assertEquals("First", database.profileDao().getSelected()?.name)
    }

    @Test
    fun aGroupRemembersTheSelectedServerMovedIntoIt() = runBlocking {
        val links = listOf("Riga", "Oslo").joinToString("\n") { "vless://id@${it.lowercase()}.example:443?security=tls#$it" }
        repository.add(links, null, AddTarget.Main("Group"))
        repository.add("vless://id@solo.example:443?security=tls#Solo")
        repository.add("vless://id@spare.example:443?security=tls#Spare")
        val servers = database.profileDao().getAll().associateBy { it.name }
        val group = database.serverGroupDao().getAll().single()
        repository.select(servers.getValue("Oslo"))
        repository.select(servers.getValue("Solo"))

        repository.moveToGroup(listOf(servers.getValue("Spare").id), GroupTarget.Existing(group.id))
        assertEquals(servers.getValue("Oslo").id, database.serverGroupDao().get(group.id)?.currentId)

        repository.moveToGroup(listOf(servers.getValue("Solo").id), GroupTarget.Existing(group.id))
        assertEquals(servers.getValue("Solo").id, database.serverGroupDao().get(group.id)?.currentId)
    }

    @Test
    fun aGroupAlwaysRemembersOneOfItsServers() = runBlocking {
        val links = listOf("Riga", "Oslo", "Tallinn").joinToString("\n") { "vless://id@${it.lowercase()}.example:443?security=tls#$it" }
        repository.add("vless://id@solo.example:443?security=tls#Solo")
        repository.add(links, null, AddTarget.Main("Group"))
        val servers = database.profileDao().getAll().associateBy { it.name }
        val remembered: suspend () -> Long? = { database.serverGroupDao().getAll().single().currentId }
        assertEquals(servers.getValue("Riga").id, remembered())

        repository.select(servers.getValue("Oslo"))
        repository.select(servers.getValue("Solo"))
        assertEquals(servers.getValue("Oslo").id, remembered())

        repository.delete(listOf(servers.getValue("Oslo")))
        assertEquals(servers.getValue("Riga").id, remembered())

        repository.removeFromGroup(listOf(servers.getValue("Riga").id))
        assertEquals(servers.getValue("Tallinn").id, remembered())
    }

    private class RecordingLog : AppLog {
        val warnings = mutableListOf<String>()
        override fun i(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, t: Throwable?) {
            warnings += message
        }
        override fun e(tag: String, message: String, t: Throwable?) = Unit
    }

    private suspend fun ProfileRepository.refreshSubscription(url: String): ProfileOperationResult =
        add(url, fileName = null, target = AddTarget.Main(""), existing = ExistingSubscription.REFRESH)

    @Test
    fun aSubscriptionAddedAgainIsAskedAboutAndACopyKeepsItsOwnHiddenServers() = runBlocking {
        subscription.links = GROUP_LINKS.lines()
        repository.refreshSubscription(SUBSCRIPTION_URL)

        assertEquals(
            ProfileOperationResult.SubscriptionExists(SUBSCRIPTION_URL),
            repository.add(SUBSCRIPTION_URL, null, AddTarget.Main(""))
        )
        repository.add(SUBSCRIPTION_URL, null, AddTarget.Main(""), ExistingSubscription.COPY)
        val (original, copy) = database.serverGroupDao().findAll(SUBSCRIPTION_URL)
        assertEquals("sub.example 2", copy.displayName)
        val hidden = database.profileDao().getAll().single { it.groupId == copy.id && it.name == "Riga" }
        repository.setHidden(listOf(hidden.id), true)

        val fetches = subscription.fetches
        subscription.links = GROUP_LINKS.lines() + "vless://id@vilnius.example:443?security=tls#Vilnius"
        repository.refreshSubscription(original.id)

        assertEquals(fetches + 1, subscription.fetches)
        val servers = database.profileDao().getAll()
        val expected = setOf("Riga", "Oslo", "Tallinn", "Vilnius")
        assertEquals(expected, servers.filter { it.groupId == original.id }.map { it.name }.toSet())
        assertEquals(expected, servers.filter { it.groupId == copy.id }.map { it.name }.toSet())
        assertEquals(listOf(hidden.id), servers.filter { it.hidden }.map { it.id })
    }

    @Test
    fun pickedSubscriptionServersGoToANewCopyWhereTheRestAreHiddenAndBothStayUpdated() = runBlocking {
        subscription.links = GROUP_LINKS.lines()
        repository.refreshSubscription(SUBSCRIPTION_URL)
        val original = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single()
        val riga = database.profileDao().getAll().single { it.name == "Riga" }

        repository.copyToNewGroup(listOf(riga.id))

        val copy = database.serverGroupDao().findAll(SUBSCRIPTION_URL).last()
        assertEquals("sub.example 2", copy.displayName)
        val before = database.profileDao().getAll()
        assertEquals(listOf("Riga"), before.filter { it.groupId == copy.id && !it.hidden }.map { it.name })
        assertEquals(setOf("Oslo", "Tallinn"), before.filter { it.groupId == copy.id && it.hidden }.map { it.name }.toSet())
        assertEquals(emptyList<ProfileEntity>(), before.filter { it.groupId == original.id && it.hidden })
        assertEquals(1, before.count { it.selected })

        subscription.links = GROUP_LINKS.lines() + "vless://id@vilnius.example:443?security=tls#Vilnius"
        repository.refreshSubscription(original.id)

        val after = database.profileDao().getAll()
        assertEquals(setOf("Riga", "Vilnius"), after.filter { it.groupId == copy.id && !it.hidden }.map { it.name }.toSet())
        assertEquals(setOf("Riga", "Oslo", "Tallinn", "Vilnius"), after.filter { it.groupId == original.id }.map { it.name }.toSet())
    }

    private class FakeSubscription : SubscriptionProfileSource {
        var links: List<String> = emptyList()
        var info = SubscriptionInfo()
        var rules: SubscriptionRules? = null
        var refusal: SubscriptionRefusal? = null
        var fetches = 0
        override suspend fun fetch(url: String): FetchedSubscription {
            fetches++
            refusal?.let { throw SubscriptionRefusedException(it) }
            return FetchedSubscription(links.mapNotNull(LinkParser::parse), info, rules)
        }
    }

    private fun rulesOf(condition: String) =
        SubscriptionRules(listOf(SubscriptionRule(condition, emptyList(), SubscriptionTarget.VPN)), emptyList(), emptyList())

    private suspend fun storedSubscriptionServer(link: String, selected: Boolean = false): ProfileEntity {
        val parsed = requireNotNull(LinkParser.parse(link))
        val groups = database.serverGroupDao()
        val groupId = groups.findAll(SUBSCRIPTION_URL).firstOrNull()?.id ?: groups.insert(ServerGroupEntity(url = SUBSCRIPTION_URL))
        val id = database.profileDao().append(
            ProfileEntity(
                name = parsed.name,
                type = parsed.protocol.wire,
                link = parsed.link,
                outboundJson = parsed.proxyJson(),
                selected = selected,
                groupId = groupId
            )
        )
        return database.profileDao().getAll().single { it.id == id }
    }

    private suspend fun names(): List<String> = database.profileDao().getAll().map { it.name }

    private fun link(host: String, name: String) = "vless://$UUID@$host.example:443?security=tls&sni=$host.example#$name"

    private suspend fun followProviderOrder() {
        database.settingsDao().upsertSettings(SettingsEntity(serverSort = ServerSort.MANUAL.wire))
    }

    private suspend fun refreshed(profile: ProfileEntity): ProfileEntity =
        database.profileDao().getAll().single { it.id == profile.id }

    @Test
    fun refreshFollowsTheSameServerWhenTheProviderRenamesIt() = runBlocking {
        followProviderOrder()
        val profile = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany")
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany%20%7C%203%20GB%20left"
        )

        assertEquals(
            ProfileOperationResult.SubscriptionSynced(added = 1, updated = 1, removed = 0, selectedDropped = false),
            repository.refreshSubscription(SUBSCRIPTION_URL)
        )

        val stored = refreshed(profile)
        assertTrue(stored.outboundJson.contains("b.example"))
        assertEquals("Germany", stored.name)
        assertEquals(listOf("Netherlands", "Germany"), names())
    }

    @Test
    fun refreshKeepsTheOwnOrderOfServersWhenSortingByPing() = runBlocking {
        storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany")
        storedSubscriptionServer("vless://$UUID@c.example:443?security=tls&sni=c.example#France")
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$UUID@c.example:443?security=tls&sni=c.example#France",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        )

        repository.refreshSubscription(SUBSCRIPTION_URL)

        assertEquals(listOf("Germany", "France", "Netherlands"), names())
    }

    @Test
    fun refreshPicksUpNewCredentialsUnderTheSameName() = runBlocking {
        val profile = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany")
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$OTHER_UUID@c.example:8443?security=tls&sni=c.example#Germany"
        )

        repository.refreshSubscription(SUBSCRIPTION_URL)

        assertTrue(refreshed(profile).outboundJson.contains("c.example"))
    }

    @Test
    fun sortingByNameKeepsTheListInNaturalOrder() = runBlocking {
        database.settingsDao().upsertSettings(SettingsEntity(serverSort = ServerSort.NAME.wire))

        repository.add("vless://id@b.example:443?security=tls#Server%2010")
        repository.add("vless://id@c.example:443?security=tls#Server%209")
        repository.add("vless://id@a.example:443?security=tls#alpha")

        assertEquals(listOf("alpha", "Server 9", "Server 10"), names())
    }

    @Test
    fun hiddenServerStaysHiddenAfterRefresh() = runBlocking {
        val hidden = storedSubscriptionServer(link("b", "Germany"))
        storedSubscriptionServer(link("c", "France"))
        repository.setHidden(listOf(hidden.id), hidden = true)
        subscription.links = listOf(link("b", "Germany"), link("c", "France"), link("a", "Netherlands"))

        repository.refreshSubscription(SUBSCRIPTION_URL)

        assertEquals(listOf("Germany"), database.profileDao().getAll().filter { it.hidden }.map { it.name })
    }

    @Test
    fun hidingTheSelectedServerSelectsTheFirstVisibleOneOfItsSubscription() = runBlocking {
        repository.add("vless://id@own.example:443?security=tls#Own")
        val first = storedSubscriptionServer(link("b", "Germany"), selected = true)
        val second = storedSubscriptionServer(link("c", "France"))
        database.profileDao().clearSelection()
        database.profileDao().markSelected(first.id)

        repository.setHidden(listOf(first.id), hidden = true)

        assertEquals(second.id, database.profileDao().getSelected()?.id)
    }

    @Test
    fun onlySubscriptionServersCanBeHidden() = runBlocking {
        repository.add("vless://id@own.example:443?security=tls#Own")
        val own = database.profileDao().getAll().single { it.name == "Own" }

        repository.setHidden(listOf(own.id), hidden = true)

        assertFalse(refreshed(own).hidden)
    }

    @Test
    fun refreshDropsServersTheSubscriptionNoLongerLists() = runBlocking {
        storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany")
        subscription.links = listOf("vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands")

        assertEquals(
            ProfileOperationResult.SubscriptionSynced(added = 1, updated = 0, removed = 1, selectedDropped = false),
            repository.refreshSubscription(SUBSCRIPTION_URL)
        )

        assertEquals(listOf("Netherlands"), names())
    }

    @Test
    fun refreshKeepsTheSelectedServerAndChainHopsItNoLongerLists() = runBlocking {
        followProviderOrder()
        val selected = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany", selected = true)
        val hop = storedSubscriptionServer("vless://$UUID@c.example:443?security=tls&sni=c.example#France")
        repository.add("vless://id@exit.example:443?security=tls#Exit")
        val exit = database.profileDao().getAll().single { it.name == "Exit" }
        assertTrue(repository.saveChain(null, "Chain", ProxyChain(ChainEntry.Server(hop.id), exit.id)))
        subscription.links = listOf("vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands")

        val result = repository.refreshSubscription(SUBSCRIPTION_URL) as ProfileOperationResult.SubscriptionSynced

        assertTrue(result.selectedDropped)
        assertEquals(0, result.removed)
        assertEquals(selected, refreshed(selected).copy(position = selected.position))
        assertEquals(listOf("Netherlands", "Germany", "France", "Exit", "Chain"), names())
    }

    @Test
    fun refreshLeavesAServerAloneWhenItsNameIsAmbiguous() = runBlocking {
        val profile = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany", selected = true)
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Germany",
            "vless://$UUID@c.example:443?security=tls&sni=c.example#Germany"
        )

        repository.refreshSubscription(SUBSCRIPTION_URL)

        assertEquals(profile.outboundJson, refreshed(profile).outboundJson)
        assertEquals(3, database.profileDao().getAll().size)
    }

    @Test
    fun refreshingASubscriptionAddedAgainUpdatesItInPlace() = runBlocking {
        followProviderOrder()
        repository.add("vless://id@before.example:443?security=tls#Before")
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        )
        repository.add(SUBSCRIPTION_URL)
        repository.add("vless://id@after.example:443?security=tls#After")
        subscription.links = listOf(
            "vless://$UUID@c.example:443?security=tls&sni=c.example#France",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        )

        repository.add(SUBSCRIPTION_URL, null, AddTarget.Main(""), ExistingSubscription.REFRESH)

        assertEquals(listOf("Before", "France", "Germany", "After"), names())
    }

    @Test
    fun subscriptionDetailsAreKeptUntilItsLastServerIsDeleted() = runBlocking {
        subscription.links = listOf("vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands")
        val notes = SubscriptionNotes("https://help.example", "tg://resolve?domain=cabinet", "Maintenance", 12)
        subscription.info = SubscriptionInfo(title = "Provider", usage = SubscriptionUsage(1, 2, 10, 1_900_000_000), notes = notes)
        repository.add(SUBSCRIPTION_URL)
        val id = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id
        repository.renameGroup(id, "  Mine ")

        val stored = requireNotNull(database.serverGroupDao().get(id))
        assertEquals("Provider", stored.title)
        assertEquals("Mine", stored.displayName)
        assertEquals(SubscriptionUsage(1, 2, 10, 1_900_000_000), stored.usage)
        assertEquals(notes, stored.notes)

        repository.delete(database.profileDao().getAll())

        assertNull(database.serverGroupDao().get(id))
    }

    @Test
    fun subscriptionRulesAreStoredAndRefreshedButTheSwitchIsLeftAlone() = runBlocking {
        subscription.links = listOf("vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands")
        subscription.rules = rulesOf("DOMAIN,a.example")
        repository.add(SUBSCRIPTION_URL)
        val id = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id
        assertFalse(requireNotNull(database.serverGroupDao().get(id)).rulesEnabled)

        repository.setSubscriptionRulesEnabled(id, true)
        subscription.rules = rulesOf("DOMAIN,b.example")
        repository.refreshSubscription(id)

        val stored = requireNotNull(database.serverGroupDao().get(id))
        assertTrue(stored.rulesEnabled)
        assertEquals(subscription.rules, stored.subscriptionRules)

        subscription.rules = null
        repository.refreshSubscription(id)

        val dropped = requireNotNull(database.serverGroupDao().get(id))
        assertNull(dropped.rules)
        assertTrue(dropped.rulesEnabled)
    }

    @Test
    fun aRefreshStoresGeoRulesAsManagedLists() = runBlocking {
        subscription.links = listOf("vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands")
        subscription.rules = ClashRulesReader.read("rules:\n  - GEOIP,RU,DIRECT\n  - GEOSITE,youtube,DIRECT")
        repository.add(SUBSCRIPTION_URL)
        val id = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id

        val stored = requireNotNull(requireNotNull(database.serverGroupDao().get(id)).subscriptionRules)

        assertEquals(
            listOf(ManagedList(RuleLists.country("ru").url, RuleSetKind.IPCIDR), ManagedList(RuleLists.geoSite("youtube").url, RuleSetKind.DOMAIN)),
            stored.managedLists
        )
    }

    @Test
    fun theSessionTakesSubscriptionRulesOnlyWhenEnabledAndTheSelectedServerBelongsToThem() = runBlocking {
        val store = RoomVpnSessionStore(database, repository, DueSubscriptionRefresher(repository, log), ConnectionType.BYPASS)
        subscription.links = listOf("vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands")
        subscription.rules = rulesOf("DOMAIN,a.example")
        repository.add(SUBSCRIPTION_URL)
        val id = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id

        assertNull(store.load().subscriptionRules)

        repository.setSubscriptionRulesEnabled(id, true)
        assertEquals(AppliedSubscriptionRules(id, requireNotNull(subscription.rules)), store.load().subscriptionRules)

        repository.add("vless://id@other.example:443?security=tls#Other")
        repository.select(database.profileDao().getAll().first { it.name == "Other" })
        assertNull(store.load().subscriptionRules)
    }

    @Test
    fun changingTheWholeGroupModeAsksTheSessionToRebuild() = runBlocking {
        val store = RoomVpnSessionStore(database, repository, DueSubscriptionRefresher(repository, log), ConnectionType.BYPASS)
        database.settingsDao().upsertSettings(SettingsEntity())
        val changes = Channel<Unit>(Channel.UNLIMITED)
        val watching = launch(Dispatchers.IO) { store.routingChanges().collect { changes.send(it) } }
        withTimeout(5.seconds) { changes.receive() }

        database.settingsDao().upsertSettings(SettingsEntity(balancerMode = BalancerMode.FASTEST.wire))

        withTimeout(5.seconds) { changes.receive() }
        watching.cancel()
    }

    @Test
    fun aWholeGroupStaysPickedUntilOneOfItsServersIsPicked() = runBlocking {
        val store = RoomVpnSessionStore(database, repository, DueSubscriptionRefresher(repository, log), ConnectionType.BYPASS)
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        )
        repository.add(SUBSCRIPTION_URL)
        repository.add("vless://id@other.example:443?security=tls#Other")
        val group = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single()
        val (_, germany, other) = database.profileDao().getAll()

        repository.select(other)
        repository.selectWholeGroup(group.id)
        assertEquals(WholeGroup(group.id, group.displayName), store.load().wholeGroup)
        assertEquals(group.id, store.load().selected?.groupId)

        repository.select(other)
        assertNull(store.load().wholeGroup)
        repository.selectGroup(group.id)
        assertEquals(WholeGroup(group.id, group.displayName), store.load().wholeGroup)

        repository.select(germany)
        assertNull(store.load().wholeGroup)
        assertEquals(germany.id, store.load().selected?.id)
    }

    @Test
    fun aWholeGroupWithOneVisibleServerRunsThatServer() = runBlocking {
        val store = RoomVpnSessionStore(database, repository, DueSubscriptionRefresher(repository, log), ConnectionType.BYPASS)
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        )
        repository.add(SUBSCRIPTION_URL)
        val group = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single()
        val (netherlands, germany) = database.profileDao().getAll()
        repository.select(netherlands)
        repository.selectWholeGroup(group.id)

        repository.setHidden(listOf(germany.id), true)
        val tree = ServerTree(database.profileDao().getAll(), database.serverGroupDao().getAll().associateBy { it.id })

        assertNull(store.load().wholeGroup)
        assertNull(tree.wholeGroupOf(store.load().selected))
        repository.setHidden(listOf(germany.id), false)
        assertEquals(WholeGroup(group.id, group.displayName), store.load().wholeGroup)
    }

    @Test
    fun aSubscriptionRemembersTheServerLastPickedInIt() = runBlocking {
        subscription.links = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        )
        repository.add(SUBSCRIPTION_URL)
        repository.add("vless://id@other.example:443?security=tls#Other")
        val (_, germany, other) = database.profileDao().getAll()

        repository.select(germany)
        repository.select(other)

        assertEquals(germany.id, database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().currentId)
        assertEquals(other.id, database.profileDao().getSelected()?.id)
    }

    @Test
    fun aNewSubscriptionLinkKeepsTheServersItStillListsAndTheSelection() = runBlocking {
        val germany = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany", selected = true)
        val group = germany.groupId!!
        repository.renameGroup(group, "Mine")
        subscription.links = listOf(
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany",
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands"
        )
        subscription.info = SubscriptionInfo(title = "Provider")

        val result = repository.changeSubscriptionUrl(group, "  $NEW_SUBSCRIPTION_URL ")

        assertEquals(ProfileOperationResult.SubscriptionSynced(added = 1, updated = 0, removed = 0, selectedDropped = false), result)
        val stored = database.serverGroupDao().get(group)!!
        assertEquals(NEW_SUBSCRIPTION_URL, stored.url)
        assertEquals("Mine", stored.name)
        assertEquals("Provider", stored.title)
        assertTrue(refreshed(germany).selected)
        assertEquals(listOf("Germany", "Netherlands"), names())
    }

    @Test
    fun aSubscriptionKeepsItsLinkWhenTheNewOneFails() = runBlocking {
        val group = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany").groupId!!

        assertEquals(ProfileOperationResult.InvalidLink, repository.changeSubscriptionUrl(group, "sub.example/new"))
        assertEquals(ProfileOperationResult.InvalidLink, repository.changeSubscriptionUrl(group, "https://sub.example/a b"))
        assertEquals(0, subscription.fetches)
        subscription.links = emptyList()
        assertEquals(ProfileOperationResult.EmptySubscription, repository.changeSubscriptionUrl(group, NEW_SUBSCRIPTION_URL))
        subscription.refusal = SubscriptionRefusal.DEVICE_LIMIT
        assertEquals(
            ProfileOperationResult.Refused(SubscriptionRefusal.DEVICE_LIMIT),
            repository.changeSubscriptionUrl(group, NEW_SUBSCRIPTION_URL)
        )

        assertEquals(SUBSCRIPTION_URL, database.serverGroupDao().get(group)?.url)
        assertEquals(listOf("Germany"), names())
    }

    @Test
    fun aSubscriptionCannotTakeTheLinkOfAnotherOne() = runBlocking {
        val group = storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany").groupId!!
        database.serverGroupDao().insert(ServerGroupEntity(url = NEW_SUBSCRIPTION_URL))

        assertEquals(
            ProfileOperationResult.SubscriptionExists(NEW_SUBSCRIPTION_URL),
            repository.changeSubscriptionUrl(group, NEW_SUBSCRIPTION_URL)
        )
        assertEquals(ProfileOperationResult.Success(affected = 0), repository.changeSubscriptionUrl(group, SUBSCRIPTION_URL))

        assertEquals(0, subscription.fetches)
        assertEquals(SUBSCRIPTION_URL, database.serverGroupDao().get(group)?.url)
    }

    @Test
    fun anEmptySubscriptionLeavesTheStoredServersAlone() = runBlocking {
        storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany")
        subscription.links = emptyList()

        assertEquals(ProfileOperationResult.EmptySubscription, repository.refreshSubscription(SUBSCRIPTION_URL))

        assertEquals(listOf("Germany"), names())
    }

    @Test
    fun aDeviceLimitRefusalLeavesTheStoredServersAlone() = runBlocking {
        storedSubscriptionServer("vless://$UUID@b.example:443?security=tls&sni=b.example#Germany")
        subscription.refusal = SubscriptionRefusal.DEVICE_LIMIT

        assertEquals(
            ProfileOperationResult.Refused(SubscriptionRefusal.DEVICE_LIMIT),
            repository.refreshSubscription(SUBSCRIPTION_URL)
        )

        assertEquals(listOf("Germany"), names())
    }

    @Test
    fun addingAFileWithSeveralLinksImportsEachServerIntoOneGroup() = runBlocking {
        val body = listOf(
            "vless://$UUID@a.example:443?security=tls&sni=a.example#Netherlands",
            "not a link",
            "vless://$UUID@b.example:443?security=tls&sni=b.example#Germany"
        ).joinToString("\n")

        assertEquals(ProfileOperationResult.Success(affected = 2), repository.add(body))

        val stored = database.profileDao().getAll()
        assertEquals(listOf("Netherlands", "Germany"), stored.map { it.name })
        val group = database.serverGroupDao().getAll().single()
        assertEquals(GroupKind.Local, group.kind)
        assertEquals(TEST_GROUP_NAME, group.displayName)
        assertTrue(stored.all { it.groupId == group.id })
    }

    @Test
    fun addingSeveralPastedLinksImportsEachServerIntoOneGroup() = runBlocking {
        val links = listOf("a.example", "b.example").mapIndexed { index, host ->
            "vpn://" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(AWG_CONFIG.replace("vpn.example.com", host).encodeToByteArray()) + "#${index + 1}"
        }

        assertEquals(ProfileOperationResult.Success(affected = 2), repository.add(links.joinToString("\n")))

        val stored = database.profileDao().getAll()
        assertEquals(listOf("1", "2"), stored.map { it.name })
        assertEquals(1, stored.map { it.groupId }.distinct().filterNotNull().size)
    }

    @Test
    fun aFileWithSeveralLinksNamesItsGroupAfterTheFile() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"), fileName = "Work servers.txt")

        assertEquals("Work servers", database.serverGroupDao().getAll().single().displayName)
    }

    @Test
    fun aSingleLinkIsAddedWithoutAGroup() = runBlocking {
        repository.add(link("a", "Netherlands"))

        assertNull(database.profileDao().getAll().single().groupId)
        assertTrue(database.serverGroupDao().getAll().isEmpty())
    }

    @Test
    fun linksAddedInsideAGroupJoinItsEnd() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"))
        repository.add(link("x", "Standalone"))
        val group = database.serverGroupDao().getAll().single()

        repository.add(link("c", "C"), null, AddTarget.Group(group.id))

        assertEquals(listOf("A", "B", "Standalone", "C"), names())
        assertEquals(listOf("A", "B", "C"), database.profileDao().getAll().filter { it.groupId == group.id }.map { it.name })
    }

    @Test
    fun linksAddedInsideASubscriptionStayStandalone() = runBlocking {
        subscription.links = listOf(link("a", "Netherlands"))
        repository.add(SUBSCRIPTION_URL)
        val id = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id

        repository.add(link("b", "Mine"), null, AddTarget.Group(id))

        assertNull(database.profileDao().getAll().single { it.name == "Mine" }.groupId)
    }

    @Test
    fun serversMovedIntoANewGroupGatherWhereTheFirstOfThemWas() = runBlocking {
        listOf("A", "B", "C", "D").forEach { repository.add(link(it.lowercase(), it)) }
        val (_, b, _, d) = database.profileDao().getAll()

        repository.moveToGroup(listOf(b.id, d.id), GroupTarget.New("Pair"))

        assertEquals(listOf("A", "B", "D", "C"), names())
        val group = database.serverGroupDao().getAll().single()
        assertEquals("Pair", group.displayName)
        assertEquals(listOf("B", "D"), database.profileDao().getAll().filter { it.groupId == group.id }.map { it.name })
    }

    @Test
    fun serversMovedIntoAGroupFollowItsLastServer() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"))
        repository.add(link("x", "X"))
        repository.add(link("y", "Y"))
        val group = database.serverGroupDao().getAll().single()
        val y = database.profileDao().getAll().single { it.name == "Y" }

        repository.moveToGroup(listOf(y.id), GroupTarget.Existing(group.id))

        assertEquals(listOf("A", "B", "Y", "X"), names())
        assertEquals(group.id, database.profileDao().getAll().single { it.name == "Y" }.groupId)
    }

    @Test
    fun aGroupEmptiedByAMoveIsRemoved() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"))
        repository.add(listOf(link("c", "C"), link("d", "D")).joinToString("\n"))
        val (first, second) = database.serverGroupDao().getAll()
        val members = database.profileDao().getAll().filter { it.groupId == second.id }.map { it.id }

        repository.moveToGroup(members, GroupTarget.Existing(first.id))

        assertEquals(listOf(first.id), database.serverGroupDao().getAll().map { it.id })
        assertTrue(database.profileDao().getAll().all { it.groupId == first.id })
    }

    @Test
    fun subscriptionServersNeverChangeGroup() = runBlocking {
        subscription.links = listOf(link("a", "Netherlands"), link("b", "Germany"))
        repository.add(SUBSCRIPTION_URL)
        val subscriptionId = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id
        val members = database.profileDao().getAll().map { it.id }

        repository.moveToGroup(members, GroupTarget.New("Mine"))
        repository.removeFromGroup(members)

        assertTrue(database.profileDao().getAll().all { it.groupId == subscriptionId })
        assertEquals(listOf(subscriptionId), database.serverGroupDao().getAll().map { it.id })
    }

    @Test
    fun serversRemovedFromAGroupStandRightAfterIt() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B"), link("c", "C")).joinToString("\n"))
        repository.add(link("x", "X"))
        val a = database.profileDao().getAll().first()

        repository.removeFromGroup(listOf(a.id))

        assertEquals(listOf("B", "C", "A", "X"), names())
        assertNull(database.profileDao().getAll().single { it.name == "A" }.groupId)
    }

    @Test
    fun removingEveryServerOfAGroupKeepsThemInPlaceAndDropsTheGroup() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"))
        repository.add(link("x", "X"))

        repository.removeFromGroup(database.profileDao().getAll().map { it.id })

        assertEquals(listOf("A", "B", "X"), names())
        assertTrue(database.serverGroupDao().getAll().isEmpty())
    }

    @Test
    fun dissolvingAGroupKeepsItsServersButNotASubscription() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"))
        val group = database.serverGroupDao().getAll().single()
        subscription.links = listOf(link("c", "C"))
        repository.add(SUBSCRIPTION_URL)
        val subscriptionId = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single().id

        repository.dissolveGroup(group.id)
        repository.dissolveGroup(subscriptionId)

        assertEquals(listOf("A", "B", "C"), names())
        assertEquals(listOf(null, null, subscriptionId), database.profileDao().getAll().map { it.groupId })
        assertEquals(listOf(subscriptionId), database.serverGroupDao().getAll().map { it.id })
    }

    @Test
    fun aLocalGroupKeepsItsNameWhenRenamedToBlankAndIsNeverRefreshed() = runBlocking {
        repository.add(listOf(link("a", "A"), link("b", "B")).joinToString("\n"))
        val group = database.serverGroupDao().getAll().single()

        repository.renameGroup(group.id, "  ")
        assertEquals(TEST_GROUP_NAME, database.serverGroupDao().get(group.id)?.name)
        repository.renameGroup(group.id, " Work ")
        assertEquals("Work", database.serverGroupDao().get(group.id)?.name)

        assertEquals(ProfileOperationResult.Success(affected = 0), repository.refreshSubscription(group.id))
        assertEquals(0, subscription.fetches)
    }

    @Test
    fun addingTextWithoutAnyLinkIsRejected() = runBlocking {
        assertEquals(ProfileOperationResult.InvalidLink, repository.add("just some notes\nand more"))
        assertTrue(database.profileDao().getAll().isEmpty())
    }

    @Test
    fun readsAConfigFileAndRejectsOversizedOrBlankOnes() {
        assertEquals(AWG_CONFIG, repository.readConfigFile { Buffer().apply { writeString(AWG_CONFIG) } })
        assertNull(repository.readConfigFile { Buffer().apply { writeString("  \n") } })
        assertNull(repository.readConfigFile { Buffer().apply { write(ByteArray(2 shl 20)) } })
        assertNull(repository.readConfigFile { null })
    }

    @Test
    fun deletingTheLastServerMovesVpnAppsToDirect() = runBlocking {
        val id = database.profileDao().insert(
            ProfileEntity(name = "Only", type = ProxyProtocol.VLESS.wire, link = "vless://id@example.com:443", outboundJson = "{}")
        )
        database.appDao().upsertApps(
            listOf(
                App("org.vpn", "Vpn", isSystemApp = false, connectionType = ConnectionType.VPN),
                App("org.dpi", "Dpi", isSystemApp = false, connectionType = ConnectionType.BYEDPI)
            )
        )

        repository.delete(listOf(database.profileDao().getAll().single { it.id == id }))

        assertEquals(ConnectionType.DIRECT, database.appDao().getApp("org.vpn")?.connectionType)
        assertEquals(ConnectionType.BYEDPI, database.appDao().getApp("org.dpi")?.connectionType)
    }

    private companion object {
        const val SUBSCRIPTION_URL = "https://sub.example/list"
        const val NEW_SUBSCRIPTION_URL = "https://sub.example/renewed"
        val GROUP_LINKS = listOf("Riga", "Oslo", "Tallinn").joinToString("\n") { "vless://id@${it.lowercase()}.example:443?security=tls#$it" }
        const val UUID = "11111111-2222-3333-4444-555555555555"
        const val OTHER_UUID = "66666666-7777-8888-9999-000000000000"

        const val STALE_DESCRIPTOR = """{"type":"wireguard","address":["10.8.1.2/32"],"private_key":"aPrivateKey=",""" +
            """"peers":[{"address":"vpn.example.com","port":51820,"public_key":"aPublicKey=",""" +
            """"pre_shared_key":"aPresharedKey=","allowed_ips":["0.0.0.0/0"],"persistent_keepalive_interval":"25-35"}]}"""

        val PLAIN_CONF = """
            [Interface]
            Address = 10.8.1.2/32
            PrivateKey = aPrivateKey=

            [Peer]
            PublicKey = aPublicKey=
            AllowedIPs = 0.0.0.0/0
            Endpoint = vpn.example.com:51820
        """.trimIndent()

        val AWG_CONFIG = """
            [Interface]
            Address = 10.8.1.2/32
            PrivateKey = aPrivateKey=
            Jc = 4

            [Peer]
            PublicKey = aPublicKey=
            PresharedKey = aPresharedKey=
            AllowedIPs = 0.0.0.0/0
            Endpoint = vpn.example.com:51820
            PersistentKeepalive = 25-35
        """.trimIndent()
    }
}
