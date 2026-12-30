package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.ruleOf
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.data.catalog.CatalogMigrations
import androidx.room.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.yulbax.erkin.data.geo.GeoBaseEntity
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.data.server.chainsInOrder
import io.github.yulbax.erkin.proxy.ProxyProtocol
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import io.github.yulbax.erkin.vpn.core.BalancerMode

class AppDatabaseUpgradeTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "erkin-db-${System.nanoTime()}").apply { mkdirs() }
    private val dbFile = File(dir, AppDatabase.FILE_NAME)

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun migratesVersionOneDatabaseAndKeepsData() = runBlocking {
        seed(version = 1, settingsColumns = SETTINGS_V1_COLUMNS, settingsValues = SETTINGS_V1_VALUES, identityHash = "legacy")

        open().useDatabase { database ->
            val settings = requireNotNull(database.settingsDao().getSettings())
            val profile = active(database)
            assertEquals(1500, profile.network.mtu)
            assertNull(profile.network.preferredFingerprint)
            assertEquals(ByeDpiDns.DEFAULT, profile.network.byeDpiDns)
            assertFalse(settings.homeHintSeen)
            assertEquals(ConnectionType.DIRECT, profile.newApps)
            assertSeededRows(database)
        }
        open().useDatabase { database -> assertSeededRows(database) }
    }

    @Test
    fun opensCurrentVersionDatabaseCreatedByPreviousBuild() = runBlocking {
        seed(version = 3, settingsColumns = SETTINGS_V3_COLUMNS, settingsValues = SETTINGS_V3_VALUES, identityHash = V3_IDENTITY_HASH)

        open().useDatabase { database ->
            val profile = active(database)
            assertEquals(TlsFingerprint.CHROME, profile.network.preferredFingerprint)
            assertEquals(ConnectionType.DIRECT, profile.newApps)
            assertSeededRows(database)
        }
    }

    @Test
    fun routeAllTrafficBecomesVpnForNewApps() = runBlocking {
        seed(version = 4, settingsColumns = SETTINGS_V4_COLUMNS, settingsValues = SETTINGS_V4_VALUES, identityHash = "legacy")

        open().useDatabase { database ->
            assertEquals(ConnectionType.VPN, active(database).newApps)
            assertSeededRows(database)
        }
    }

    @Test
    fun subscriptionServersAreLinkedToOneSubscriptionRecord() = runBlocking {
        seed(version = 4, settingsColumns = SETTINGS_V4_COLUMNS, settingsValues = SETTINGS_V4_VALUES, identityHash = "legacy")
        BundledSQLiteDriver().open(dbFile.absolutePath).use { connection ->
            connection.execSQL(
                "INSERT INTO `profiles` (name, type, link, outboundJson, selected, subscriptionUrl) VALUES " +
                    "('A', 'vless', 'vless://id@a.example:443', '{}', 0, '$SUBSCRIPTION_URL'), " +
                    "('B', 'vless', 'vless://id@b.example:443', '{}', 0, '$SUBSCRIPTION_URL')"
            )
        }

        open().useDatabase { database ->
            val subscription = database.serverGroupDao().findAll(SUBSCRIPTION_URL).single()
            val servers = database.serverDao().getAll()
            assertEquals(listOf(null, subscription.id, subscription.id), servers.map { it.groupId })

            database.serverGroupDao().deleteEmpty()
            assertEquals(subscription, database.serverGroupDao().get(subscription.id))
            database.serverDao().deleteMany(servers.filter { it.groupId != null })
            database.serverGroupDao().deleteEmpty()
            assertNull(database.serverGroupDao().get(subscription.id))
        }
    }

    @Test
    fun aSubscriptionCanBeAddedAgainAfterTheUpgradeAndTheStoredOneStays() = runBlocking {
        seedSchema(36) { connection ->
            connection.execSQL("INSERT INTO `server_groups` (id, url, updatedAt, rulesEnabled, wholeGroup) VALUES (1, '$SUBSCRIPTION_URL', 0, 0, 0)")
            connection.execSQL(
                "INSERT INTO `profiles` (id, name, type, link, outboundJson, selected, groupId, position, hidden) " +
                    "VALUES (1, 'A', 'vless', 'vless://id@a.example:443', '{}', 1, 1, 1, 0)"
            )
        }

        open().useDatabase { database ->
            val groups = database.serverGroupDao()
            val copy = groups.insert(ServerGroupEntity(url = SUBSCRIPTION_URL))
            assertEquals(listOf(1L, copy), groups.findAll(SUBSCRIPTION_URL).map { it.id })
            assertEquals(listOf(1L), database.serverDao().getAll().map { it.groupId })
        }
    }

    @Test
    fun pendingAppsMoveIntoTheAppsTable() = runBlocking {
        seedVersion27()

        open().useDatabase { database ->
            assertEquals(
                mapOf("org.pending" to "org.pending", "org.installed" to "Installed"),
                database.appDao().getAll().associate { it.packageName to it.name }
            )
            assertEquals(Channel(ConnectionType.BYEDPI), database.channelOf("org.pending"))
            assertEquals(ConnectionType.VPN, database.channelOf("org.installed")?.type)
        }
    }

    private suspend fun assertSeededRows(database: AppDatabase) {
        assertEquals(Channel(ConnectionType.BYEDPI), database.channelOf("com.example.app"))
        assertEquals(listOf(AppEntity("com.example.app", "Example", isSystemApp = false)), database.appDao().getAll())
        val server = requireNotNull(database.running().server)
        assertEquals(ProxyProtocol.VLESS.wire, server.type)
        assertEquals(ProxyProtocol.VLESS, server.protocol)
        assertEquals("Example", server.name)
        assertEquals(server.id.toInt(), server.position)
    }

    @Test
    fun openingTheDatabaseGivesEveryGroupARememberedServerAndTheSelectedOneToItsGroup() = runBlocking {
        open().useDatabase { database ->
            val groups = database.serverGroupDao()
            val forgetful = groups.insert(ServerGroupEntity(name = "Forgetful"))
            val stale = groups.insert(ServerGroupEntity(name = "Stale", currentId = 999))
            val mismatched = groups.insert(ServerGroupEntity(name = "Mismatched"))
            val servers = database.serverDao()
            servers.insert(ServerEntity(name = "a", link = "vless://a", groupId = forgetful, position = 1))
            servers.insert(ServerEntity(name = "b", link = "vless://b", groupId = stale, position = 2))
            val kept = servers.insert(ServerEntity(name = "c", link = "vless://c", groupId = mismatched, position = 3))
            val main = servers.insert(ServerEntity(name = "d", link = "vless://d", groupId = mismatched, position = 4))
            groups.updateCurrent(mismatched, kept)
            database.profileDao().setMain(active(database).id.value, serverId = main, groupId = null)
        }

        open().useDatabase { database ->
            val servers = database.serverDao().getAll().associateBy { it.name }
            val remembered = database.serverGroupDao().getAll().associate { it.name to it.currentId }

            assertEquals(
                mapOf("Forgetful" to servers.getValue("a").id, "Stale" to servers.getValue("b").id, "Mismatched" to servers.getValue("d").id),
                remembered
            )
        }
    }

    @Test
    fun theUpgradeAddsTheSystemResolverToTheServiceDnsOfAnExistingInstall() = runBlocking {
        seedSchema(38) { connection -> insertSettings(connection, 38, dnsDirect = "8.8.8.8\n1.1.1.1") }

        open().useDatabase { database ->
            assertEquals(ServiceDns(listOf("8.8.8.8", "1.1.1.1"), system = true), active(database).network.serviceDns)
        }
    }

    @Test
    fun anExistingInstallKeepsSpreadingSitesAcrossTheWholeGroup() = runBlocking {
        seedSchema(39) { connection -> insertSettings(connection, 39, dnsDirect = "system\n1.1.1.1") }

        open().useDatabase { database ->
            assertEquals(BalancerMode.BY_SITE, requireNotNull(database.settingsDao().getSettings()).balancerMode())
        }
    }

    @Test
    fun theUpgradeMovesRoutingAndNetworkSettingsIntoTheFirstProfile() = runBlocking {
        seedSchema(43) { connection ->
            insertSettings(connection, 43, dnsDirect = "system")
            connection.execSQL("UPDATE `settings` SET mtu = 1400, byeDpiArgs = '-o1', newAppsConnectionType = 'BYEDPI', autoConnect = 1")
            connection.execSQL(
                "INSERT INTO `servers` (id, name, type, link, outboundJson, selected, groupId, position, hidden, chainPosition) VALUES " +
                    "(1, 'A', 'vless', 'vless://id@a.example:443', '{}', 0, NULL, 1, 0, 0), " +
                    "(2, 'B', 'vless', 'vless://id@b.example:443', '{}', 1, NULL, 2, 0, 0)"
            )
            connection.execSQL("INSERT INTO `apps` VALUES ('org.vpn', 'Vpn', 0, 'VPN', NULL, 1), ('org.direct', 'Direct', 0, 'DIRECT', '/usr/bin/direct', NULL)")
            connection.execSQL("INSERT INTO `routing_rules` (type, value, target, position, serverId, app) VALUES ('suffix', 'ru', 'DIRECT', 1, NULL, NULL)")
        }

        open().useDatabase { database ->
            val profile = active(database)
            assertEquals(listOf(profile), testProfiles(database).all())
            assertEquals("", profile.name)
            assertEquals(1400, profile.network.mtu)
            assertEquals("-o1", profile.byeDpiArgs)
            assertEquals(ConnectionType.BYEDPI, profile.newApps)
            assertEquals(MainRoute.Server(2), profile.main)
            assertEquals(true, database.settingsDao().getSettings()?.autoConnect)
            assertEquals(mapOf("org.vpn" to Channel(ConnectionType.VPN, 1), "org.direct" to Channel(ConnectionType.DIRECT)), profile.channels)
            assertEquals("/usr/bin/direct", database.appDao().getAll().single { it.packageName == "org.direct" }.path)
            assertEquals(listOf("ru"), profile.rules.map { it.rule.conditions.single().value })
        }
    }

    @Test
    fun theUpgradeGivesEveryProfileItsOwnMainServer() = runBlocking {
        val settings = "'VPN', '', 1400, 'enable', '1.1.1.1', 'system', '1.1.1.1', 'tls', 1, 0, 0, ''"
        seedSchema(44) { connection ->
            connection.execSQL("INSERT INTO `server_groups` (id, name, rulesEnabled, wholeGroup, updatedAt, currentId) VALUES (5, 'Office', 0, 1, 0, 2)")
            connection.execSQL(
                "INSERT INTO `servers` (id, name, type, link, outboundJson, selected, groupId, position, hidden, chainPosition) VALUES " +
                    "(1, 'Own', 'vless', 'vless://id@a.example:443', '{}', 0, NULL, 1, 0, 0), " +
                    "(2, 'B', 'vless', 'vless://id@b.example:443', '{}', 1, 5, 2, 0, 0), " +
                    "(3, 'C', 'vless', 'vless://id@c.example:443', '{}', 0, 5, 3, 0, 0)"
            )
            connection.execSQL(
                "INSERT INTO `profiles` (id, name, position, active, serverId, newAppsConnectionType, byeDpiArgs, mtu, ipv6Mode, dnsRemote, dnsDirect, " +
                    "byeDpiDnsAddress, byeDpiDnsTransport, sniff, bypassLan, blockQuic, preferredFingerprint) VALUES " +
                    "(1, '', 1, 0, 1, $settings), (2, 'Work', 2, 1, 1, $settings), (3, 'Lost', 3, 0, 77, $settings)"
            )
            connection.execSQL("INSERT INTO `apps` VALUES ('org.vpn', 'Vpn', 0, NULL)")
            connection.execSQL("INSERT INTO `app_routes` VALUES (1, 'org.vpn', 'VPN', 3), (2, 'org.vpn', 'VPN', 77)")
            connection.execSQL(
                "INSERT INTO `routing_rules` (profileId, type, value, target, position, serverId, app) VALUES " +
                    "(1, 'suffix', 'ru', 'VPN', 1, 3, NULL), (2, 'suffix', 'by', 'VPN', 1, 77, NULL)"
            )
        }

        open().useDatabase { database ->
            val (main, work, lost) = testProfiles(database).all()
            assertEquals(listOf(MainRoute.Server(1), MainRoute.WholeGroup(5), MainRoute.Server(1)), listOf(main, work, lost).map { it.main })
            assertEquals(listOf(false, true, false), listOf(main, work, lost).map { it.active })
            assertEquals(3, listOf(main, work, lost).map { it.uid }.toSet().size)
            assertEquals(Channel(ConnectionType.VPN, 3), main.channels["org.vpn"])
            assertEquals(Channel(ConnectionType.VPN), work.channels["org.vpn"])
            assertEquals(listOf(3L), main.rules.map { it.rule.serverId })
            assertEquals(listOf(null), work.rules.map { it.rule.serverId })
            assertEquals(5L, (database.running() as MainServer.Whole).group.id)
            assertEquals(1400, work.network.mtu)
        }
    }

    @Test
    fun theUpgradeTurnsCountryListsIntoCountryRulesAndForgetsTheirFiles() = runBlocking {
        val prefix = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo/geoip/"
        val settings = "'VPN', '', 1400, 'enable', '1.1.1.1', 'system', '1.1.1.1', 'tls', 1, 0, 0, ''"
        seedSchema(45) { connection ->
            connection.execSQL(
                "INSERT INTO `profiles` (id, uid, name, position, active, mainServerId, mainGroupId, newAppsConnectionType, byeDpiArgs, mtu, ipv6Mode, " +
                    "dnsRemote, dnsDirect, byeDpiDnsAddress, byeDpiDnsTransport, sniff, bypassLan, blockQuic, preferredFingerprint) VALUES " +
                    "(1, 'u1', '', 1, 1, NULL, NULL, $settings)"
            )
            connection.execSQL(
                "INSERT INTO `routing_rules` (profileId, type, value, target, position, serverId, app) VALUES " +
                    "(1, 'ruleset', '${prefix}ru.mrs', 'DIRECT', 1, NULL, NULL), " +
                    "(1, 'ruleset', '${prefix}ir.mrs', 'VPN', 2, NULL, 'org.vpn'), " +
                    "(1, 'ruleset', 'https://example.com/ads.txt', 'BLOCK', 3, NULL, NULL), " +
                    "(1, 'ruleset', '${prefix}private.mrs', 'DIRECT', 4, NULL, NULL)"
            )
            connection.execSQL(
                "INSERT INTO `rule_lists` (source, entries, kind) VALUES " +
                    "('${prefix}ru.mrs', 10, 'ipcidr'), ('${prefix}de.mrs', 5, 'ipcidr'), ('https://example.com/ads.txt', 3, NULL)"
            )
        }

        open().useDatabase { database ->
            assertEquals(
                listOf("country" to "RU", "country" to "IR", "ruleset" to "https://example.com/ads.txt", "ruleset" to "${prefix}private.mrs"),
                active(database).rules.map { saved -> saved.rule.conditions.single().let { it.match.wire to it.value } }
            )
            assertEquals("org.vpn", active(database).rules[1].rule.app)
            assertEquals(listOf("https://example.com/ads.txt"), database.ruleListDao().observeAll().first().map { it.source })
            assertEquals(emptyList<GeoBaseEntity>(), database.geoBaseDao().observeAll().first())
        }
    }

    @Test
    fun theUpgradeTurnsBuiltInListsIntoCatalogSetsAndMergesTelegram() = runBlocking {
        val geo = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo"
        val hagezi = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt"
        val settings = "'VPN', '', 1400, 'enable', '1.1.1.1', 'system', '1.1.1.1', 'tls', 1, 0, 0, ''"
        seedSchema(46) { connection ->
            connection.execSQL(
                "INSERT INTO `profiles` (id, uid, name, position, active, mainServerId, mainGroupId, newAppsConnectionType, byeDpiArgs, mtu, ipv6Mode, " +
                    "dnsRemote, dnsDirect, byeDpiDnsAddress, byeDpiDnsTransport, sniff, bypassLan, blockQuic, preferredFingerprint) VALUES " +
                    "(1, 'u1', '', 1, 1, NULL, NULL, $settings)"
            )
            connection.execSQL(
                "INSERT INTO `routing_rules` (profileId, type, value, target, position, serverId, app) VALUES " +
                    "(1, 'ruleset', '$geo/geosite/youtube.mrs', 'BYEDPI', 1, NULL, NULL), " +
                    "(1, 'ruleset', '$geo/geosite/telegram.mrs', 'VPN', 2, NULL, NULL), " +
                    "(1, 'ruleset', '$geo/geoip/telegram.mrs', 'VPN', 3, NULL, NULL), " +
                    "(1, 'ruleset', 'https://example.com/ads.txt', 'BLOCK', 4, NULL, NULL), " +
                    "(1, 'ruleset', '$geo/geoip/telegram.mrs', 'DIRECT', 5, NULL, NULL)"
            )
            connection.execSQL(
                "INSERT INTO `rule_lists` (source, entries, kind) VALUES " +
                    "('$geo/geosite/youtube.mrs', 10, 'domain'), ('$geo/geosite/telegram.mrs', 5, 'domain'), " +
                    "('$geo/geoip/telegram.mrs', 5, 'ipcidr'), ('$hagezi', 100, 'domain'), ('https://example.com/ads.txt', 3, NULL)"
            )
        }

        open().useDatabase { database ->
            assertEquals(
                listOf(
                    "catalog" to "youtube",
                    "catalog" to "telegram",
                    "ruleset" to "https://example.com/ads.txt",
                    "ruleset" to "$geo/geoip/telegram.mrs"
                ),
                active(database).rules.map { saved -> saved.rule.conditions.single().let { it.match.wire to it.value } }
            )
            assertEquals(listOf("youtube", "telegram", "hagezi-light"), database.catalogSetDao().ids())
            assertEquals(
                setOf("$geo/geoip/telegram.mrs", "https://example.com/ads.txt"),
                database.ruleListDao().observeAll().first().map { it.source }.toSet()
            )
        }
    }

    @Test
    fun theUpgradeOnLinuxForgetsChannelsThatOnlyFollowedNewApps() = runBlocking {
        seedRoutesOfVersion48()

        open(PlatformChannels(ConnectionType.VPN, inherits = true)).useDatabase { database ->
            assertEquals(listOf("/usr/bin/bash" to ConnectionType.DIRECT), routes(database))
        }
    }

    @Test
    fun theUpgradeElsewhereKeepsEveryChannel() = runBlocking {
        seedRoutesOfVersion48()

        open().useDatabase { database ->
            assertEquals(listOf("/usr/bin/bash" to ConnectionType.DIRECT, "/usr/bin/curl" to ConnectionType.VPN), routes(database))
        }
    }

    private fun seedRoutesOfVersion48() = seedSchema(48) { connection ->
        val settings = "'VPN', '', 1400, 'enable', '1.1.1.1', 'system', '1.1.1.1', 'tls', 1, 0, 0, ''"
        connection.execSQL(
            "INSERT INTO `profiles` (id, uid, name, position, active, mainServerId, mainGroupId, newAppsConnectionType, byeDpiArgs, mtu, ipv6Mode, " +
                "dnsRemote, dnsDirect, byeDpiDnsAddress, byeDpiDnsTransport, sniff, bypassLan, blockQuic, preferredFingerprint) VALUES " +
                "(1, 'u1', '', 1, 1, NULL, NULL, $settings)"
        )
        connection.execSQL(
            "INSERT INTO `app_routes` (profileId, packageName, connectionType, serverId) VALUES " +
                "(1, '/usr/bin/curl', 'VPN', NULL), (1, '/usr/bin/bash', 'DIRECT', NULL)"
        )
    }

    @Test
    fun theUpgradeTurnsEveryRuleIntoARuleWithOneCondition() = runBlocking {
        seedSchema(49) { connection ->
            val settings = "'VPN', '', 1400, 'enable', '1.1.1.1', 'system', '1.1.1.1', 'tls', 1, 0, 0, ''"
            connection.execSQL("INSERT INTO `servers` (id, name, type, link, outboundJson, position, hidden, chainPosition) VALUES (7, 'Home', 'vless', 'vless://id@a.example:443', '{}', 1, 0, 0)")
            connection.execSQL(
                "INSERT INTO `profiles` (id, uid, name, position, active, mainServerId, mainGroupId, newAppsConnectionType, byeDpiArgs, mtu, ipv6Mode, " +
                    "dnsRemote, dnsDirect, byeDpiDnsAddress, byeDpiDnsTransport, sniff, bypassLan, blockQuic, preferredFingerprint) VALUES " +
                    "(1, 'u1', '', 1, 1, 7, NULL, $settings), (2, 'u2', 'Work', 2, 0, 7, NULL, $settings)"
            )
            connection.execSQL(
                "INSERT INTO `routing_rules` (id, profileId, type, value, target, position, serverId, app) VALUES " +
                    "(3, 1, 'catalog', 'youtube', 'BYEDPI', 2, NULL, NULL), (5, 1, 'suffix', 'ru', 'VPN', 1, 7, 'org.app'), " +
                    "(9, 2, 'suffix', 'ru', 'DIRECT', 1, NULL, NULL)"
            )
        }

        open().useDatabase { database ->
            val (home, work) = testProfiles(database, PlatformChannels(ConnectionType.DIRECT)).all()
            assertEquals(
                listOf(
                    SavedRule(5, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.VPN, serverId = 7, app = "org.app")),
                    SavedRule(3, ruleOf(RuleMatch.CATALOG, "youtube", RuleTarget.BYEDPI))
                ),
                home.rules
            )
            assertEquals(listOf(SavedRule(9, ruleOf(RuleMatch.DOMAIN_SUFFIX, "ru", RuleTarget.DIRECT))), work.rules)
        }
    }

    private suspend fun routes(database: AppDatabase) =
        database.profileDao().getAll().single().routes.map { it.packageName to it.connectionType }.sortedBy { it.first }

    @Test
    fun anImportedBackupGetsTheSameCatalogRules() {
        val geo = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo"
        fun rule(value: String, target: String = "VPN", app: String? = null) =
            LegacyRule(type = "ruleset", value = value, target = target, app = app)

        val upgraded = CatalogMigrations.upgraded(
            listOf(rule("$geo/geosite/telegram.mrs"), rule("$geo/geoip/telegram.mrs"), rule("$geo/geoip/telegram.mrs", app = "org.app"))
        )

        assertEquals(
            listOf("catalog" to "telegram", "ruleset" to "$geo/geoip/telegram.mrs"),
            upgraded.map { it.type to it.value }
        )
        assertEquals("org.app", upgraded.last().app)
    }

    private suspend fun active(database: AppDatabase): Profile = testProfiles(database, PlatformChannels(ConnectionType.DIRECT)).active()

    @Test
    fun chainsKeepTheirOrderAfterTheUpgradeAndThenMoveOnTheirOwn() = runBlocking {
        seedSchema(40) { connection ->
            connection.execSQL(
                "INSERT INTO `profiles` (id, name, type, link, outboundJson, selected, groupId, position, hidden) VALUES " +
                    "(1, 'A', 'vless', 'vless://id@a.example:443', '{}', 1, NULL, 1, 0), " +
                    "(2, 'Late', '${ProxyChain.TYPE}', '', '{}', 0, NULL, 4, 0), " +
                    "(3, 'Early', '${ProxyChain.TYPE}', '', '{}', 0, NULL, 2, 0), " +
                    "(4, 'B', 'vless', 'vless://id@b.example:443', '{}', 0, NULL, 3, 0)"
            )
        }

        open().useDatabase { database ->
            val servers = database.serverDao()
            assertEquals(listOf(3L, 2L), servers.getAll().chainsInOrder().map { it.id })
            val added = servers.appendChain(ServerEntity(name = "New", type = ProxyChain.TYPE))
            servers.reorderChains(listOf(added, 3L, 2L))
            assertEquals(listOf(added, 3L, 2L), servers.getAll().chainsInOrder().map { it.id })
            assertEquals(listOf(1L, 3L, 4L, 2L, added), servers.getAll().map { it.id })
        }
    }

    private fun insertSettings(connection: SQLiteConnection, version: Int, dnsDirect: String) {
        val settings = Json.parseToJsonElement(File("schemas/${AppDatabase::class.qualifiedName}/$version.json").readText())
            .jsonObject.getValue("database").jsonObject.getValue("entities").jsonArray.map { it.jsonObject }
            .first { it.getValue("tableName").jsonPrimitive.content == "settings" }
        val fields = settings.getValue("fields").jsonArray.map { it.jsonObject }
        val columns = fields.joinToString { "`${it.getValue("columnName").jsonPrimitive.content}`" }
        val values = fields.joinToString { field ->
            when {
                field.getValue("columnName").jsonPrimitive.content == "id" -> "1"
                field.getValue("columnName").jsonPrimitive.content == "dnsDirect" -> "'${dnsDirect.replace("\n", "' || char(10) || '")}'"
                field.getValue("affinity").jsonPrimitive.content == "TEXT" -> "''"
                else -> "0"
            }
        }
        connection.execSQL("INSERT INTO `settings` ($columns) VALUES ($values)")
    }

    private fun open(channels: PlatformChannels? = null): AppDatabase =
        AppDatabase.build(Room.databaseBuilder<AppDatabase>(name = dbFile.absolutePath), appsCanBypass = true, channels)

    private suspend fun AppDatabase.useDatabase(block: suspend (AppDatabase) -> Unit) {
        try {
            block(this)
        } finally {
            close()
        }
    }

    private fun seed(version: Int, settingsColumns: String, settingsValues: String, identityHash: String) {
        BundledSQLiteDriver().open(dbFile.absolutePath).use { connection ->
            connection.execSQL(
                "CREATE TABLE `apps` (`packageName` TEXT NOT NULL, `name` TEXT NOT NULL, `isSystemApp` INTEGER NOT NULL, " +
                    "`connectionType` TEXT NOT NULL, PRIMARY KEY(`packageName`))"
            )
            connection.execSQL("CREATE TABLE `settings` ($settingsColumns, PRIMARY KEY(`id`))")
            connection.execSQL(
                "CREATE TABLE `profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, `link` TEXT NOT NULL, `outboundJson` TEXT NOT NULL, `selected` INTEGER NOT NULL, " +
                    "`subscriptionUrl` TEXT NOT NULL)"
            )
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$identityHash')")
            connection.execSQL("INSERT INTO `apps` VALUES ('com.example.app', 'Example', 0, 'BYEDPI')")
            connection.execSQL("INSERT INTO `settings` VALUES ($settingsValues)")
            connection.execSQL(
                "INSERT INTO `profiles` (name, type, link, outboundJson, selected, subscriptionUrl) VALUES " +
                    "('Example', 'vless', 'vless://id@example.com:443', '{\"type\":\"vless\"}', 1, '')"
            )
            connection.execSQL("PRAGMA user_version = $version")
        }
    }

    private fun seedVersion27() = seedSchema(27) { connection ->
        connection.execSQL("INSERT INTO `pending_apps` VALUES ('org.pending', 'BYEDPI', NULL)")
        connection.execSQL("INSERT INTO `apps` VALUES ('org.installed', 'Installed', 0, 'VPN', NULL, NULL)")
    }

    private fun seedSchema(version: Int, rows: (SQLiteConnection) -> Unit) {
        val schema = Json.parseToJsonElement(File("schemas/${AppDatabase::class.qualifiedName}/$version.json").readText())
            .jsonObject.getValue("database").jsonObject
        BundledSQLiteDriver().open(dbFile.absolutePath).use { connection ->
            for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                connection.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray?.forEach { index ->
                    connection.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
            rows(connection)
            connection.execSQL("PRAGMA user_version = $version")
        }
    }

    private companion object {
        const val SUBSCRIPTION_URL = "https://sub.example/list"
        const val V3_IDENTITY_HASH = "b93f15925f5dda6d2dc3488b9b0a0006"
        const val SETTINGS_V1_COLUMNS =
            "`id` INTEGER NOT NULL, `showSystemApps` INTEGER NOT NULL, `byeDpiArgs` TEXT NOT NULL, `tunStack` TEXT NOT NULL, " +
                "`mtu` INTEGER NOT NULL, `ipv6Mode` TEXT NOT NULL, `dnsRemote` TEXT NOT NULL, `dnsDirect` TEXT NOT NULL, " +
                "`sniff` INTEGER NOT NULL, `bypassLan` INTEGER NOT NULL, `autoConnect` INTEGER NOT NULL"
        const val SETTINGS_V3_COLUMNS = SETTINGS_V1_COLUMNS +
            ", `preferredFingerprint` TEXT NOT NULL, `homeHintSeen` INTEGER NOT NULL, `appsHintSeen` INTEGER NOT NULL"
        const val SETTINGS_V1_VALUES = "1, 0, '', 'gvisor', 1500, 'disable', '1.1.1.1', '1.1.1.1', 1, 0, 0"
        const val SETTINGS_V3_VALUES = "$SETTINGS_V1_VALUES, 'chrome', 1, 0"
        const val SETTINGS_V4_COLUMNS = "$SETTINGS_V3_COLUMNS, `routeAllTraffic` INTEGER NOT NULL"
        const val SETTINGS_V4_VALUES = "$SETTINGS_V3_VALUES, 1"
    }
}
