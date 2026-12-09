package io.github.yulbax.erkin.data

import androidx.room.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import io.github.yulbax.erkin.data.profile.ProxyChain
import io.github.yulbax.erkin.data.profile.chainsInOrder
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
            assertEquals(1500, settings.mtu)
            assertEquals("", settings.preferredFingerprint)
            assertEquals(ByeDpiDns.DEFAULT, settings.networkOptions().byeDpiDns)
            assertFalse(settings.homeHintSeen)
            assertEquals(ConnectionType.DIRECT, settings.newAppsConnectionType(ConnectionType.DIRECT))
            assertSeededRows(database)
        }
        open().useDatabase { database -> assertSeededRows(database) }
    }

    @Test
    fun opensCurrentVersionDatabaseCreatedByPreviousBuild() = runBlocking {
        seed(version = 3, settingsColumns = SETTINGS_V3_COLUMNS, settingsValues = SETTINGS_V3_VALUES, identityHash = V3_IDENTITY_HASH)

        open().useDatabase { database ->
            val settings = requireNotNull(database.settingsDao().getSettings())
            assertEquals("chrome", settings.preferredFingerprint)
            assertEquals(ConnectionType.DIRECT, settings.newAppsConnectionType(ConnectionType.DIRECT))
            assertSeededRows(database)
        }
    }

    @Test
    fun routeAllTrafficBecomesVpnForNewApps() = runBlocking {
        seed(version = 4, settingsColumns = SETTINGS_V4_COLUMNS, settingsValues = SETTINGS_V4_VALUES, identityHash = "legacy")

        open().useDatabase { database ->
            val settings = requireNotNull(database.settingsDao().getSettings())
            assertEquals(ConnectionType.VPN, settings.newAppsConnectionType(ConnectionType.DIRECT))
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
            val profiles = database.profileDao().getAll()
            assertEquals(listOf(null, subscription.id, subscription.id), profiles.map { it.groupId })

            database.serverGroupDao().deleteEmpty()
            assertEquals(subscription, database.serverGroupDao().get(subscription.id))
            database.profileDao().deleteMany(profiles.filter { it.groupId != null })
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
            assertEquals(listOf(1L), database.profileDao().getAll().map { it.groupId })
        }
    }

    @Test
    fun pendingAppsMoveIntoTheAppsTable() = runBlocking {
        seedVersion27()

        open().useDatabase { database ->
            val pending = requireNotNull(database.appDao().getApp("org.pending"))
            assertEquals("org.pending", pending.name)
            assertEquals(ConnectionType.BYEDPI, pending.connectionType)
            assertNull(pending.serverId)
            val installed = requireNotNull(database.appDao().getApp("org.installed"))
            assertEquals("Installed", installed.name)
            assertEquals(ConnectionType.VPN, installed.connectionType)
        }
    }

    private suspend fun assertSeededRows(database: AppDatabase) {
        assertEquals(ConnectionType.BYEDPI, database.appDao().getApp("com.example.app")?.connectionType)
        assertNull(database.appDao().getApp("com.example.app")?.path)
        val profile: ProfileEntity = database.profileDao().observeSelected().first()!!
        assertEquals(ProxyProtocol.VLESS.wire, profile.type)
        assertEquals(ProxyProtocol.VLESS, profile.protocol)
        assertEquals("Example", profile.name)
        assertEquals(profile.id.toInt(), profile.position)
    }

    @Test
    fun openingTheDatabaseGivesEveryGroupARememberedServerAndTheSelectedOneToItsGroup() = runBlocking {
        open().useDatabase { database ->
            val groups = database.serverGroupDao()
            val forgetful = groups.insert(ServerGroupEntity(name = "Forgetful"))
            val stale = groups.insert(ServerGroupEntity(name = "Stale", currentId = 999))
            val mismatched = groups.insert(ServerGroupEntity(name = "Mismatched"))
            val profiles = database.profileDao()
            profiles.insert(ProfileEntity(name = "a", link = "vless://a", groupId = forgetful, position = 1))
            profiles.insert(ProfileEntity(name = "b", link = "vless://b", groupId = stale, position = 2))
            val kept = profiles.insert(ProfileEntity(name = "c", link = "vless://c", groupId = mismatched, position = 3))
            profiles.insert(ProfileEntity(name = "d", link = "vless://d", groupId = mismatched, position = 4, selected = true))
            groups.updateCurrent(mismatched, kept)
        }

        open().useDatabase { database ->
            val servers = database.profileDao().getAll().associateBy { it.name }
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
            val settings = requireNotNull(database.settingsDao().getSettings())
            assertEquals(ServiceDns(listOf("8.8.8.8", "1.1.1.1"), system = true), settings.networkOptions().serviceDns)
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
            val profiles = database.profileDao()
            assertEquals(listOf(3L, 2L), profiles.getAll().chainsInOrder().map { it.id })
            val added = profiles.appendChain(ProfileEntity(name = "New", type = ProxyChain.TYPE))
            profiles.reorderChains(listOf(added, 3L, 2L))
            assertEquals(listOf(added, 3L, 2L), profiles.getAll().chainsInOrder().map { it.id })
            assertEquals(listOf(1L, 3L, 4L, 2L, added), profiles.getAll().map { it.id })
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

    private fun open(): AppDatabase = AppDatabase.build(Room.databaseBuilder<AppDatabase>(name = dbFile.absolutePath), appsCanBypass = true)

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
