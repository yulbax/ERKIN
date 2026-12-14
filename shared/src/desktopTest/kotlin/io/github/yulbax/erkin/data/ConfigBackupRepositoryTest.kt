package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import androidx.room.Room
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.add
import io.github.yulbax.erkin.data.profile.AddTarget
import io.github.yulbax.erkin.data.profile.FetchedSubscription
import io.github.yulbax.erkin.data.profile.SubscriptionProfileSource
import io.github.yulbax.erkin.data.profile.ChainEntry
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.Hwid
import io.github.yulbax.erkin.data.profile.testDeviceIdentity
import io.github.yulbax.erkin.data.profile.ProxyChain
import io.github.yulbax.erkin.data.profile.ServerKind
import io.github.yulbax.erkin.data.profile.kind
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.util.AppLog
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
    private val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
    private val repository = ConfigBackupRepository(
        database,
        ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog),
        ByeDpiSiteLists(database) { "en" },
        testDeviceIdentity(),
        appsCanBypass = true
    )

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun theHwidMovesOnlyWhenItIsChosenOnBothEnds() = runBlocking {
        val source = testDeviceIdentity()
        source.replace("abcdef123456")
        val exporter = ConfigBackupRepository(database, ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(database) { "en" }, source, appsCanBypass = true)
        val settingsOnly = BackupSelection(settings = true, apps = false, profiles = false, rules = false)

        assertNull(BackupCodec.decode(exporter.export(settingsOnly))?.hwid)
        val backup = requireNotNull(BackupCodec.decode(exporter.export(settingsOnly.copy(hwid = true))))
        assertEquals("abcdef123456", backup.hwid)

        val target = testDeviceIdentity()
        val importer = ConfigBackupRepository(database, ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(database) { "en" }, target, appsCanBypass = true)
        importer.apply(backup, settingsOnly)
        assertEquals(Hwid.System("9774d56d682e549c"), target.hwid.value)
        importer.apply(backup, settingsOnly.copy(hwid = true))
        assertEquals(Hwid.Custom("abcdef123456"), target.hwid.value)
    }

    @Test
    fun aFileOffersOnlyItsSectionsAndTheHwidStaysUncheckedByDefault() {
        val backup = AppConfigBackup(version = AppConfigBackup.CURRENT_VERSION, settings = SettingsEntity(), rules = emptyList(), hwid = "abcdef123456")
        val offered = BackupSection.offeredBy(backup)

        assertEquals(listOf(BackupSection.SETTINGS, BackupSection.RULES, BackupSection.HWID), offered)
        assertEquals(BackupSelection(settings = true, apps = false, profiles = false, rules = true, hwid = false), BackupSelection.defaultFor(offered))
        assertEquals(BackupSelection(settings = true, apps = true, profiles = true, rules = true, hwid = true), BackupSelection.of(BackupSection.entries))
    }

    @Test
    fun aBackupWithABrokenHwidIsRejected() {
        assertFalse(BackupCodec.isValid(AppConfigBackup(version = AppConfigBackup.CURRENT_VERSION, hwid = "has space")))
        assertTrue(BackupCodec.isValid(AppConfigBackup(version = AppConfigBackup.CURRENT_VERSION, hwid = "abcdef123456")))
    }

    @Test
    fun importingSettingsCarriesTheNewAppsChannel() = runBlocking {
        database.settingsDao().upsertSettings(SettingsEntity(mtu = 1500))
        val backup = AppConfigBackup(
            version = AppConfigBackup.CURRENT_VERSION,
            settings = SettingsEntity(mtu = 1280, newAppsConnectionType = ConnectionType.BYEDPI.wire)
        )

        repository.apply(backup, BackupSelection(settings = true, apps = false, profiles = false, rules = false))

        val settings = requireNotNull(database.settingsDao().getSettings())
        assertEquals(1280, settings.mtu)
        assertEquals(ConnectionType.BYEDPI, settings.newAppsConnectionType(ConnectionType.DIRECT))
    }

    @Test
    fun rulesRoundTripInOrderAndSkipDuplicates() = runBlocking {
        val dao = database.routingRuleDao()
        dao.append(RoutingRuleEntity(type = RuleMatch.DOMAIN_SUFFIX.wire, value = "ru", target = RuleTarget.DIRECT.wire))
        dao.append(RoutingRuleEntity(type = RuleMatch.IP_CIDR.wire, value = "1.1.1.1/32", target = RuleTarget.BLOCK.wire))
        val only = BackupSelection(settings = false, apps = false, profiles = false, rules = true)
        val exported = requireNotNull(BackupCodec.decode(repository.export(only)))
        assertEquals(listOf("ru", "1.1.1.1/32"), exported.rules?.map { it.value })

        dao.delete(dao.getAll().first())
        val result = repository.apply(exported, only)

        assertEquals(1, result.rulesAdded)
        assertEquals(1, result.rulesSkipped)
        assertEquals(listOf("1.1.1.1/32", "ru"), dao.getAll().map { it.value })
        val broken = exported.copy(rules = listOf(RoutingRuleEntity(type = RuleMatch.DOMAIN_SUFFIX.wire, value = "a,b", target = RuleTarget.DIRECT.wire)))
        assertFalse(BackupCodec.isValid(broken))
    }

    @Test
    fun aRuleServerIsRenumberedOnRestoreAndDroppedWithoutProfiles() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        profiles.add("vless://id@home.example:443?security=tls#Home")
        val homeId = database.profileDao().getAll().single().id
        database.routingRuleDao().append(
            RoutingRuleEntity(type = RuleMatch.DOMAIN_SUFFIX.wire, value = "ru", target = RuleTarget.VPN.wire, serverId = homeId)
        )
        val withProfiles = BackupSelection(settings = false, apps = false, profiles = true, rules = true)
        val rulesOnly = withProfiles.copy(profiles = false)

        assertEquals(homeId, requireNotNull(BackupCodec.decode(repository.export(withProfiles))).rules?.single()?.serverId)
        assertNull(requireNotNull(BackupCodec.decode(repository.export(rulesOnly))).rules?.single()?.serverId)

        val fresh = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            fresh.profileDao().append(ProfileEntity(name = "Other", type = "vless", link = "vless://id@other.example:443?security=tls#Other", outboundJson = "{}"))
            val target = ConfigBackupRepository(fresh, ProfileRepository(fresh, fresh.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(fresh) { "en" }, testDeviceIdentity(), appsCanBypass = true)
            target.apply(requireNotNull(BackupCodec.decode(repository.export(withProfiles))), withProfiles)

            val home = fresh.profileDao().getAll().first { it.name == "Home" }
            assertEquals(home.id, fresh.routingRuleDao().getAll().single().serverId)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun deletingAServerClearsItFromRulesAndChangingTheChannelForgetsIt() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        profiles.add("vless://id@main.example:443?security=tls#Main")
        profiles.add("vless://id@home.example:443?security=tls#Home")
        val home = database.profileDao().getAll().first { it.name == "Home" }
        val rules = RoutingRuleRepository(database)
        rules.add(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN)
        val stored = { runBlocking { database.routingRuleDao().getAll().single() } }

        rules.setServer(stored(), home.id)
        assertEquals(home.id, stored().serverId)
        rules.setTarget(stored(), RuleTarget.DIRECT)
        assertNull(stored().serverId)

        rules.setServer(stored(), home.id)
        assertEquals(RuleTarget.VPN.wire, stored().target)
        profiles.delete(listOf(home))
        assertNull(stored().serverId)
    }

    @Test
    fun aRuleKeepsItsServerOnlyWhileItGoesThroughTheVpn() = runBlocking {
        val rules = RoutingRuleRepository(database)
        val dao = database.routingRuleDao()

        rules.add(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, serverId = 7)
        assertEquals(7L, dao.getAll().single().serverId)
        rules.update(dao.getAll().single(), RuleMatch.DOMAIN_SUFFIX, "by", RuleTarget.VPN, serverId = 8, app = null)
        assertEquals(8L, dao.getAll().single().serverId)
        rules.update(dao.getAll().single(), RuleMatch.DOMAIN_SUFFIX, "by", RuleTarget.DIRECT, serverId = 8, app = null)
        assertNull(dao.getAll().single().serverId)
        rules.add(RuleMatch.DOMAIN_SUFFIX, "kz", RuleTarget.BYEDPI, serverId = 7)
        assertNull(dao.getAll().last().serverId)
    }

    @Test
    fun unbindingServersMovesTheirAppsAndRulesToTheMainServer() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        profiles.add("vless://id@main.example:443?security=tls#Main")
        profiles.add("vless://id@down.example:443?security=tls#Down")
        profiles.add("vless://id@up.example:443?security=tls#Up")
        val byName = database.profileDao().getAll().associateBy { it.name }
        val down = byName.getValue("Down").id
        val up = byName.getValue("Up").id
        database.appDao().upsertApps(
            listOf(
                App("org.down", "Down", isSystemApp = false, connectionType = ConnectionType.VPN, serverId = down),
                App("org.up", "Up", isSystemApp = false, connectionType = ConnectionType.VPN, serverId = up)
            )
        )
        database.routingRuleDao().append(
            RoutingRuleEntity(type = RuleMatch.DOMAIN_SUFFIX.wire, value = "ru", target = RuleTarget.VPN.wire, serverId = down)
        )

        profiles.unbindServers(setOf(down))

        val apps = database.appDao().getAllAppsSnapshot().associateBy { it.packageName }
        assertNull(apps.getValue("org.down").serverId)
        assertEquals(ConnectionType.VPN, apps.getValue("org.down").connectionType)
        assertEquals(up, apps.getValue("org.up").serverId)
        assertNull(database.routingRuleDao().getAll().single().serverId)
    }

    @Test
    fun chainsRoundTripWithTheirHopsRenumbered() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        profiles.add("vless://id@entry.example:443?security=tls#Entry")
        profiles.add("vless://id@exit.example:443?security=tls#Exit")
        val (entry, exit) = database.profileDao().getAll()
        profiles.saveChain(null, "", ProxyChain(ChainEntry.Server(entry.id), exit.id))
        val only = BackupSelection(settings = false, apps = false, profiles = true, rules = false)
        val exported = requireNotNull(BackupCodec.decode(repository.export(only)))

        val fresh = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            fresh.profileDao().append(ProfileEntity(name = "Other", type = "vless", link = "vless://id@other.example:443?security=tls#Other", outboundJson = "{}"))
            val target = ConfigBackupRepository(fresh, ProfileRepository(fresh, fresh.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(fresh) { "en" }, testDeviceIdentity(), appsCanBypass = true)
            val result = target.apply(exported, only)
            val imported = fresh.profileDao().getAll()
            val byName = imported.associateBy { it.name }
            val chain = (requireNotNull(byName["Entry → Exit"]).kind as ServerKind.Chain).chain

            assertEquals(3, result.profilesAdded)
            assertEquals(ProxyChain(ChainEntry.Server(requireNotNull(byName["Entry"]).id), requireNotNull(byName["Exit"]).id), chain)
            assertEquals(0, target.apply(exported, only).profilesAdded)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun appServersSubscriptionNamesAndMissingAppsSurviveARestore() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        profiles.add("vless://id@main.example:443?security=tls#Main")
        val subscriptionId = database.serverGroupDao().insert(ServerGroupEntity(url = "https://sub.example/list"))
        database.serverGroupDao().rename(subscriptionId, "Home")
        val homeId = database.profileDao().append(
            ProfileEntity(name = "Home", type = "vless", link = "vless://id@home.example:443?security=tls#Home", outboundJson = "{}", groupId = subscriptionId)
        )
        database.appDao().upsertApps(
            listOf(
                App("org.bound", "Bound", isSystemApp = false, connectionType = ConnectionType.VPN, serverId = homeId),
                App("org.later", "Later", isSystemApp = false, connectionType = ConnectionType.BYEDPI)
            )
        )
        val all = BackupSelection(settings = false, apps = true, profiles = true, rules = false)
        val exported = requireNotNull(BackupCodec.decode(repository.export(all)))

        val fresh = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            fresh.appDao().upsertApp(App("org.bound", "Bound", isSystemApp = false, connectionType = ConnectionType.DIRECT))
            val target = ConfigBackupRepository(fresh, ProfileRepository(fresh, fresh.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(fresh) { "en" }, testDeviceIdentity(), appsCanBypass = true)
            val result = target.apply(exported, all)
            val home = fresh.profileDao().getAll().single { it.name == "Home" }

            assertEquals(1, result.applied)
            assertEquals(1, result.deferred)
            assertEquals(home.id, fresh.appDao().getApp("org.bound")?.serverId)
            assertEquals(listOf("Home"), fresh.serverGroupDao().findAll("https://sub.example/list").map { it.name })

            fresh.appDao().addApps(listOf(App("org.later", "Later", isSystemApp = false)))
            assertEquals(ConnectionType.BYEDPI, fresh.appDao().getApp("org.later")?.connectionType)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun copiesOfOneSubscriptionComeBackAsSeparateGroupsWithTheirOwnHiddenServers() = runBlocking {
        val url = "https://sub.example/list"
        val groups = database.serverGroupDao()
        val original = groups.insert(ServerGroupEntity(url = url))
        val copy = groups.insert(ServerGroupEntity(url = url, name = "Work"))
        listOf(original, copy).forEach { groupId ->
            listOf("Riga", "Oslo").forEach { name ->
                database.profileDao().append(
                    ProfileEntity(
                        name = name, type = "vless", link = "vless://id@${name.lowercase()}.example:443?security=tls#$name",
                        outboundJson = "{}", groupId = groupId, hidden = groupId == copy && name == "Riga"
                    )
                )
            }
        }
        val only = BackupSelection(settings = false, apps = false, profiles = true, rules = false)
        val exported = requireNotNull(BackupCodec.decode(repository.export(only)))

        val fresh = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            val target = ConfigBackupRepository(fresh, ProfileRepository(fresh, fresh.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(fresh) { "en" }, testDeviceIdentity(), appsCanBypass = true)
            assertEquals(4, target.apply(exported, only).profilesAdded)
            assertEquals(0, target.apply(exported, only).profilesAdded)

            val restored = fresh.serverGroupDao().findAll(url)
            val servers = fresh.profileDao().getAll()
            assertEquals(listOf(null, "Work"), restored.map { it.name })
            assertEquals(
                restored.map { group -> servers.filter { it.groupId == group.id }.filter { it.hidden }.map { it.name } },
                listOf(emptyList(), listOf("Riga"))
            )
            assertEquals(listOf(2, 2), restored.map { group -> servers.count { it.groupId == group.id } })
        } finally {
            fresh.close()
        }
    }

    @Test
    fun theSelectedServerAndEachGroupsRememberedOneSurviveARestore() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        val links = listOf("Riga", "Oslo", "Tallinn").joinToString("\n") { "vless://id@${it.lowercase()}.example:443?security=tls#$it" }
        profiles.add(links, null, AddTarget.Main("Group"))
        profiles.add("vless://id@solo.example:443?security=tls#Solo")
        val servers = database.profileDao().getAll().associateBy { it.name }
        profiles.select(servers.getValue("Oslo"))
        profiles.select(servers.getValue("Solo"))
        val only = BackupSelection(settings = false, apps = false, profiles = true, rules = false)
        val exported = requireNotNull(BackupCodec.decode(repository.export(only)))

        val fresh = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            val target = ConfigBackupRepository(fresh, ProfileRepository(fresh, fresh.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(fresh) { "en" }, testDeviceIdentity(), appsCanBypass = true)
            target.apply(exported, only)
            val restored = fresh.profileDao().getAll().associateBy { it.name }

            assertEquals("Solo", fresh.profileDao().getSelected()?.name)
            assertEquals(restored.getValue("Oslo").id, fresh.serverGroupDao().getAll().single().currentId)

            target.apply(exported.copy(profiles = exported.profiles?.map { it.copy(remembered = it.name == "Riga") }), only)
            assertEquals(restored.getValue("Oslo").id, fresh.serverGroupDao().getAll().single().currentId)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun aGroupPickedWholeIsPickedWholeAfterARestore() = runBlocking {
        val profiles = ProfileRepository(database, database.profileDao(), NoSubscriptions, SilentLog)
        val links = listOf("Riga", "Oslo").joinToString("\n") { "vless://id@${it.lowercase()}.example:443?security=tls#$it" }
        profiles.add(links, null, AddTarget.Main("Group"))
        profiles.selectWholeGroup(database.serverGroupDao().getAll().single().id)
        val only = BackupSelection(settings = false, apps = false, profiles = true, rules = false)
        val exported = requireNotNull(BackupCodec.decode(repository.export(only)))

        val fresh = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            val target = ConfigBackupRepository(fresh, ProfileRepository(fresh, fresh.profileDao(), NoSubscriptions, SilentLog), ByeDpiSiteLists(fresh) { "en" }, testDeviceIdentity(), appsCanBypass = true)
            target.apply(exported, only)

            assertTrue(fresh.serverGroupDao().getAll().single().wholeGroup)
        } finally {
            fresh.close()
        }
    }

    private object NoSubscriptions : SubscriptionProfileSource {
        override suspend fun fetch(url: String): FetchedSubscription = FetchedSubscription(emptyList())
    }

    private object SilentLog : AppLog {
        override fun i(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, t: Throwable?) = Unit
        override fun e(tag: String, message: String, t: Throwable?) = Unit
    }
}
