package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.vpn.ruleOf
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.data.server.AddTarget
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.Hwid
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.add
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.data.server.testDeviceIdentity
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupRepositoryTest {
    private val database = testDatabase()
    private val profiles = testProfiles(database)
    private val servers = testServers(database)
    private val rules = RoutingRuleRepository(database)
    private val repository = testBackups(database)
    private val everything = BackupSelection(profiles = true, servers = true, settings = true)

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun theHwidMovesOnlyWhenItIsChosenOnBothEnds() = runBlocking {
        val source = testDeviceIdentity()
        source.replace("abcdef123456")
        val exporter = testBackups(database, device = source)
        val settingsOnly = BackupSelection(settings = true)

        assertNull(decoded(exporter.export(settingsOnly)).hwid)
        val backup = decoded(exporter.export(settingsOnly.copy(hwid = true)))
        assertEquals("abcdef123456", backup.hwid)

        val target = testDeviceIdentity()
        val importer = testBackups(database, device = target)
        importer.apply(backup, settingsOnly)
        assertEquals(Hwid.System("9774d56d682e549c"), target.hwid.value)
        importer.apply(backup, settingsOnly.copy(hwid = true))
        assertEquals(Hwid.Custom("abcdef123456"), target.hwid.value)
    }

    @Test
    fun aFileOffersOnlyItsSectionsAndTheHwidStaysUncheckedByDefault() {
        val backup = AppConfigBackup(
            version = AppConfigBackup.CURRENT_VERSION,
            settings = SettingsEntity(),
            profiles = listOf(ProfileBackup(uid = "a")),
            hwid = "abcdef123456"
        )
        val offered = BackupSection.offeredBy(backup)

        assertEquals(listOf(BackupSection.PROFILES, BackupSection.SETTINGS, BackupSection.HWID), offered)
        assertEquals(BackupSelection(profiles = true, settings = true), BackupSelection.defaultFor(offered))
        assertEquals(BackupSelection(profiles = true, servers = true, settings = true, hwid = true), BackupSelection.of(BackupSection.entries))
    }

    @Test
    fun aBackupWithABrokenHwidIsRejected() {
        assertFalse(BackupCodec.isValid(AppConfigBackup(version = AppConfigBackup.CURRENT_VERSION, hwid = "has space")))
        assertTrue(BackupCodec.isValid(AppConfigBackup(version = AppConfigBackup.CURRENT_VERSION, hwid = "abcdef123456")))
    }

    @Test
    fun aCleanInstallGetsExactlyTheProfilesOfTheFile() = runBlocking {
        servers.add(link("Home"))
        servers.add(link("Office"))
        val home = active()
        servers.select(home, named("Home"))
        database.assign(app("org.main", ConnectionType.BLOCK))
        val work = requireNotNull(profiles.create(home, "Work"))
        servers.select(work, named("Office"))
        profiles.setChannels(work, listOf(app("org.main", ConnectionType.DIRECT), app("org.work", ConnectionType.VPN, named("Home").id)))
        rules.add(work, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, named("Home").id))
        profiles.setByeDpiArgs(work, "-o1")
        profiles.updateNetwork(work) { it.copy(mtu = 1300) }
        val exported = decoded(repository.export(everything))

        onFresh { fresh, target ->
            fresh.serverDao().append(ServerEntity(name = "Other", type = "vless", link = link("Other"), outboundJson = "{}"))

            assertEquals(ImportResult(profilesAdded = 2, serversAdded = 2), target.apply(exported, everything))

            val (main, restored) = testProfiles(fresh).all()
            val ids = fresh.serverDao().getAll().associate { it.name to it.id }
            assertEquals(profiles.all().map { it.uid }, listOf(main, restored).map { it.uid })
            assertEquals(listOf("" to false, "Work" to true), listOf(main, restored).map { it.name to it.active })
            assertEquals(mapOf("org.main" to Channel(ConnectionType.BLOCK)), main.channels)
            assertEquals(MainRoute.Server(ids.getValue("Home")), main.main)
            assertEquals(
                mapOf("org.main" to Channel(ConnectionType.DIRECT), "org.work" to Channel(ConnectionType.VPN, ids.getValue("Home"))),
                restored.channels
            )
            assertEquals(MainRoute.Server(ids.getValue("Office")), restored.main)
            assertEquals(listOf("ru" to ids.getValue("Home")), restored.rules.map { it.rule.conditions.single().value to it.rule.serverId })
            assertEquals("-o1" to 1300, restored.byeDpiArgs to restored.network.mtu)
        }
    }

    @Test
    fun aDeviceInUseKeepsItsProfilesAndGetsTheOthersNextToThem() = runBlocking {
        database.assign(app("org.main", ConnectionType.BLOCK))
        profiles.create(active(), "Work")
        val exported = decoded(repository.export(everything))

        onFresh { fresh, target ->
            fresh.assign(app("org.own", ConnectionType.DIRECT))
            val own = fresh.activeProfile()

            val result = target.apply(exported, everything)

            assertEquals(2, result.profilesAdded)
            assertEquals(own, fresh.activeProfile())
            assertEquals(listOf("", "", "Work"), testProfiles(fresh).all().map { it.name })
        }
    }

    @Test
    fun aCleanInstallRunsTheActiveProfileOfTheFileEvenWhenTheDefaultOneCameUnchanged() = runBlocking {
        val work = requireNotNull(profiles.create(active(), "Work"))
        profiles.setByeDpiArgs(work, "-o1")
        val exported = decoded(repository.export(everything))

        onFresh { fresh, target ->
            assertEquals(ImportResult(profilesAdded = 1, profilesSkipped = 1), target.apply(exported, everything))

            assertEquals(listOf("" to false, "Work" to true), testProfiles(fresh).all().map { it.name to it.active })
        }
    }

    @Test
    fun aProfileWithoutAServerKeepsTheOneTheDeviceUses() = runBlocking {
        database.assign(app("org.main", ConnectionType.BLOCK))
        val exported = decoded(repository.export(BackupSelection(profiles = true)))

        onFresh { fresh, target ->
            val stored = testServers(fresh)
            stored.add(link("Riga"))
            stored.add(link("Oslo"))
            val oslo = fresh.serverDao().getAll().first { it.name == "Oslo" }
            fresh.run(oslo)

            target.apply(exported, BackupSelection(profiles = true))

            assertEquals(Channel(ConnectionType.BLOCK), fresh.channelOf("org.main"))
            assertEquals(oslo.id, fresh.running().server?.id)
        }
    }

    @Test
    fun aFileFromBeforeProfilesHadTheirOwnServersBringsThemAllBack() = runBlocking {
        val text = requireNotNull(javaClass.getResource("/backups/v10.json")).readText()

        onFresh { fresh, target ->
            assertEquals(ImportResult(profilesAdded = 3, serversAdded = 3), target.apply(decoded(text), everything))

            val (current, home, work) = testProfiles(fresh).all()
            val servers = fresh.serverDao().getAll().associate { it.name to it.id }
            assertEquals(listOf(true, false, false), listOf(current, home, work).map { it.active })
            assertEquals(MainRoute.WholeGroup(fresh.serverGroupDao().getAll().single().id), current.main)
            assertEquals(MainRoute.Server(servers.getValue("Solo")), home.main)
            assertEquals(Channel(ConnectionType.VPN, servers.getValue("Solo")), current.channels["org.telegram.messenger"])
            assertEquals(listOf(servers.getValue("Oslo")), work.rules.map { it.rule.serverId })
        }
    }

    @Test
    fun theSameFileImportedAgainAddsNothingAndAChangedProfileIsNotOverwritten() = runBlocking {
        servers.add(link("Home"))
        database.assign(app("org.main", ConnectionType.BLOCK))
        val exported = decoded(repository.export(everything))

        assertEquals(ImportResult(profilesSkipped = 1, serversSkipped = 1), repository.apply(exported, everything))

        database.assign(app("org.main", ConnectionType.DIRECT))
        val changed = database.activeProfile()
        assertEquals(1, repository.apply(exported, everything).profilesAdded)
        val (kept, added) = profiles.all()
        assertEquals(changed, kept)
        assertEquals(mapOf("org.main" to Channel(ConnectionType.BLOCK)), added.channels)
        assertTrue(added.uid != kept.uid)
        assertEquals(0, repository.apply(exported, everything).profilesAdded)
    }

    @Test
    fun aFileWithoutServersIsRecognisedOnceItsProfilesGotAServer() = runBlocking {
        servers.add(link("Home"))
        database.assign(app("org.main", ConnectionType.BLOCK))
        val profilesOnly = BackupSelection(profiles = true)
        val exported = decoded(repository.export(profilesOnly))
        assertNull(exported.profiles?.single()?.mainServer)

        assertEquals(0, repository.apply(exported, profilesOnly).profilesAdded)
    }

    @Test
    fun twoProfilesOfOneNameBothSurvive() = runBlocking {
        val home = active()
        val first = requireNotNull(profiles.create(home, "Work"))
        profiles.setByeDpiArgs(first, "-o1")
        profiles.create(home, "Work")
        val exported = decoded(repository.export(everything))

        onFresh { fresh, target ->
            target.apply(exported, everything)

            assertEquals(listOf("", "Work", "Work"), testProfiles(fresh).all().map { it.name })
            assertEquals(listOf("", "-o1", ""), testProfiles(fresh).all().map { it.byeDpiArgs })
        }
    }

    @Test
    fun aSingleProfileCanBeExportedOnItsOwn() = runBlocking {
        database.assign(app("org.main", ConnectionType.BLOCK))
        val exported = decoded(repository.export(BackupSelection(profiles = true)))

        assertEquals(listOf(BackupSection.PROFILES), BackupSection.offeredBy(exported))
        onFresh { fresh, target ->
            assertEquals(1, target.apply(exported, BackupSelection(profiles = true)).profilesAdded)
            assertEquals(Channel(ConnectionType.BLOCK), fresh.channelOf("org.main"))
            assertEquals(1, testProfiles(fresh).all().size)
        }
    }

    @Test
    fun theCommandLineSwitchesToTheImportedProfileEvenWhenItIsAlreadyThere() = runBlocking {
        val home = active()
        database.assign(app("org.main", ConnectionType.BLOCK))
        val exported = decoded(repository.export(everything))
        profiles.create(home, "Work")

        assertEquals(0, repository.apply(exported, everything, activate = true).profilesAdded)

        assertEquals(home, active())
    }

    @Test
    fun aFreshInstallWhereLocalAppsBypassTheVpnIsStillUntouched() = runBlocking {
        database.assign(app("org.main", ConnectionType.BLOCK))
        val exported = decoded(repository.export(everything))
        val android = PlatformChannels(ConnectionType.VPN, localAppsBypass = true)

        onFresh(android) { fresh, target ->
            val local = testProfiles(fresh, android)
            local.learn(listOf("ru.bank", "com.vk.app", "org.other").map { InstalledApp(it, it, isSystemApp = false, isLaunchable = true) })

            target.apply(exported, everything)

            assertEquals(listOf(mapOf("org.main" to Channel(ConnectionType.BLOCK))), local.all().map { it.channels })
        }
    }

    @Test
    fun anUnsetChannelForNewAppsBecomesThePlatformDefaultForGood() = runBlocking {
        val backup = AppConfigBackup(
            version = AppConfigBackup.CURRENT_VERSION,
            profiles = listOf(ProfileBackup(uid = "a", settings = ProfileSettings(mtu = 1280)))
        )

        onFresh(PlatformChannels(ConnectionType.VPN)) { fresh, target ->
            target.apply(backup, everything)

            assertEquals(listOf("VPN"), fresh.profileDao().rows().map { it.settings.newAppsConnectionType })
            assertEquals(1280, fresh.activeProfile().network.mtu)
        }
    }

    @Test
    fun theWholeGroupOfAProfileAndTheOneEachGroupRemembersSurviveARestore() = runBlocking {
        servers.add(listOf("Riga", "Oslo", "Tallinn").joinToString("\n", transform = ::link), null, AddTarget.Main("Group"))
        servers.add(link("Solo"))
        val group = database.serverGroupDao().getAll().single().id
        val home = active()
        servers.select(home, named("Oslo"))
        servers.selectWholeGroup(home, group)
        val work = requireNotNull(profiles.create(home, "Work"))
        servers.select(work, named("Solo"))
        val exported = decoded(repository.export(everything))

        onFresh { fresh, target ->
            target.apply(exported, everything)

            val restored = fresh.serverGroupDao().getAll().single()
            val oslo = fresh.serverDao().getAll().single { it.name == "Oslo" }.id
            assertEquals("Solo", (fresh.running() as MainServer.Single).server.name)
            assertEquals(oslo, restored.currentId)
            assertTrue(restored.wholeGroup)
            testProfiles(fresh).activate(testProfiles(fresh).all().first().id)
            assertEquals(restored.id, (fresh.running() as MainServer.Whole).group.id)

            target.apply(exported.copy(servers = exported.servers?.map { it.copy(remembered = it.name == "Riga") }), BackupSelection(servers = true))
            assertEquals(oslo, fresh.serverGroupDao().getAll().single().currentId)
        }
    }

    @Test
    fun aRuleServerIsRenumberedOnRestoreAndDroppedWithoutServers() = runBlocking {
        servers.add(link("Home"))
        rules.add(active(), ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, named("Home").id))

        val withServers = decoded(repository.export(everything))
        assertEquals(named("Home").id, withServers.profiles?.single()?.rules?.single()?.serverId)
        assertNull(decoded(repository.export(everything.copy(servers = false))).profiles?.single()?.rules?.single()?.serverId)

        onFresh { fresh, target ->
            fresh.serverDao().append(ServerEntity(name = "Other", type = "vless", link = link("Other"), outboundJson = "{}"))
            target.apply(withServers, everything)

            val home = fresh.serverDao().getAll().first { it.name == "Home" }
            assertEquals(listOf(home.id), fresh.activeProfile().rules.map { it.rule.serverId })
        }
    }

    @Test
    fun deletingAServerClearsItFromRulesAndChangingTheChannelForgetsIt() = runBlocking {
        servers.add(link("Home"))
        servers.add(link("Other"))
        val home = named("Home")
        rules.add(active(), ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN))

        rules.setRoute(saved().id, RuleTarget.VPN, home.id)
        assertEquals(home.id, rule().serverId)
        rules.setRoute(saved().id, RuleTarget.DIRECT, home.id)
        assertNull(rule().serverId)

        rules.setRoute(saved().id, RuleTarget.VPN, home.id)
        assertEquals(RuleTarget.VPN, rule().target)
        servers.delete(listOf(home))
        assertNull(rule().serverId)
    }

    @Test
    fun aRuleKeepsAServerOnlyWhileItExistsAndTheRuleGoesThroughTheVpn() = runBlocking {
        servers.add(link("Home"))
        val home = named("Home").id

        rules.add(active(), ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, serverId = 77))
        assertNull(rule().serverId)
        rules.update(saved().id, ruleOf(RuleMatch.DOMAIN_SUFFIX, "by", RuleTarget.VPN, serverId = home))
        assertEquals(home, rule().serverId)
        rules.update(saved().id, ruleOf(RuleMatch.DOMAIN_SUFFIX, "by", RuleTarget.DIRECT, serverId = home))
        assertNull(rule().serverId)
        rules.add(active(), ruleOf(RuleMatch.DOMAIN_SUFFIX, "kz", RuleTarget.BYEDPI, serverId = home))
        assertNull(database.activeProfile().rules.last().rule.serverId)
    }

    @Test
    fun chainsRoundTripWithTheirHopsRenumbered() = runBlocking {
        servers.add(link("Entry"))
        servers.add(link("Exit"))
        servers.saveChain(null, "", ProxyChain(ChainEntry.Server(named("Entry").id), named("Exit").id))
        val only = BackupSelection(servers = true)
        val exported = decoded(repository.export(only))

        onFresh { fresh, target ->
            fresh.serverDao().append(ServerEntity(name = "Other", type = "vless", link = link("Other"), outboundJson = "{}"))
            val result = target.apply(exported, only)
            val byName = fresh.serverDao().getAll().associateBy { it.name }
            val chain = (byName.getValue("Entry → Exit").kind as ServerKind.Chain).chain

            assertEquals(3, result.serversAdded)
            assertEquals(ProxyChain(ChainEntry.Server(byName.getValue("Entry").id), byName.getValue("Exit").id), chain)
            assertEquals(0, target.apply(exported, only).serversAdded)
        }
    }

    @Test
    fun aSubscriptionKeepsItsNameAndAppsNotInstalledYetKeepTheirChannel() = runBlocking {
        val subscription = database.serverGroupDao().insert(ServerGroupEntity(url = SUBSCRIPTION, name = "Home"))
        val bound = database.serverDao().append(
            ServerEntity(name = "Bound", type = "vless", link = link("Bound"), outboundJson = "{}", groupId = subscription)
        )
        servers.settle()
        database.assign(app("org.bound", ConnectionType.VPN, bound), app("org.later", ConnectionType.BYEDPI))
        val exported = decoded(repository.export(everything))

        onFresh { fresh, target ->
            target.apply(exported, everything)
            val home = fresh.serverDao().getAll().single { it.name == "Bound" }

            testProfiles(fresh).learn(listOf(InstalledApp("org.later", "Later", isSystemApp = false, isLaunchable = true)))

            assertEquals(Channel(ConnectionType.VPN, home.id), fresh.channelOf("org.bound"))
            assertEquals(Channel(ConnectionType.BYEDPI), fresh.channelOf("org.later"))
            assertEquals(listOf("Home"), fresh.serverGroupDao().findAll(SUBSCRIPTION).map { it.name })
        }
    }

    @Test
    fun copiesOfOneSubscriptionComeBackAsSeparateGroupsWithTheirOwnHiddenServers() = runBlocking {
        val groups = database.serverGroupDao()
        val original = groups.insert(ServerGroupEntity(url = SUBSCRIPTION))
        val copy = groups.insert(ServerGroupEntity(url = SUBSCRIPTION, name = "Work"))
        listOf(original, copy).forEach { groupId ->
            listOf("Riga", "Oslo").forEach { name ->
                database.serverDao().append(
                    ServerEntity(
                        name = name, type = "vless", link = link(name),
                        outboundJson = "{}", groupId = groupId, hidden = groupId == copy && name == "Riga"
                    )
                )
            }
        }
        val only = BackupSelection(servers = true)
        val exported = decoded(repository.export(only))

        onFresh { fresh, target ->
            assertEquals(4, target.apply(exported, only).serversAdded)
            assertEquals(0, target.apply(exported, only).serversAdded)

            val restored = fresh.serverGroupDao().findAll(SUBSCRIPTION)
            val stored = fresh.serverDao().getAll()
            assertEquals(listOf(null, "Work"), restored.map { it.name })
            assertEquals(
                restored.map { group -> stored.filter { it.groupId == group.id }.filter { it.hidden }.map { it.name } },
                listOf(emptyList(), listOf("Riga"))
            )
            assertEquals(listOf(2, 2), restored.map { group -> stored.count { it.groupId == group.id } })
        }
    }

    private suspend fun onFresh(
        platform: PlatformChannels = PlatformChannels(ConnectionType.BYPASS),
        check: suspend (AppDatabase, ConfigBackupRepository) -> Unit
    ) {
        val fresh = testDatabase()
        try {
            check(fresh, testBackups(fresh, testProfiles(fresh, platform)))
        } finally {
            fresh.close()
        }
    }

    private fun decoded(text: String): AppConfigBackup = requireNotNull(BackupCodec.decode(text, appsCanBypass = true))

    private suspend fun active(): ProfileId = database.activeProfile().id

    private suspend fun saved() = database.activeProfile().rules.single()

    private suspend fun rule() = saved().rule

    private suspend fun named(name: String): ServerEntity = database.serverDao().getAll().first { it.name == name }

    private fun app(id: String, channel: ConnectionType, server: Long? = null) = App(id, id, isSystemApp = false, channel, serverId = server)

    private fun link(name: String) = "vless://id@${name.lowercase()}.example:443?security=tls#$name"

    private companion object {
        const val SUBSCRIPTION = "https://sub.example/list"
    }
}
