package io.github.yulbax.erkin.data.profile

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

internal object ProfileMigrations {
    private val SETTINGS = listOf(
        "newAppsConnectionType", "byeDpiArgs", "mtu", "ipv6Mode", "dnsRemote", "dnsDirect",
        "byeDpiDnsAddress", "byeDpiDnsTransport", "sniff", "bypassLan", "blockQuic", "preferredFingerprint"
    )
    private val SETTINGS_LIST = SETTINGS.joinToString()
    private const val SETTINGS_SCHEMA =
        "`newAppsConnectionType` TEXT NOT NULL, `byeDpiArgs` TEXT NOT NULL, `mtu` INTEGER NOT NULL, `ipv6Mode` TEXT NOT NULL, " +
            "`dnsRemote` TEXT NOT NULL, `dnsDirect` TEXT NOT NULL, `byeDpiDnsAddress` TEXT NOT NULL, `byeDpiDnsTransport` TEXT NOT NULL, " +
            "`sniff` INTEGER NOT NULL, `bypassLan` INTEGER NOT NULL, `blockQuic` INTEGER NOT NULL, `preferredFingerprint` TEXT NOT NULL"

    private val MOVE_SETTINGS_INTO_PROFILES = object : Migration(43, 44) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE `profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`position` INTEGER NOT NULL, `active` INTEGER NOT NULL, `serverId` INTEGER, $SETTINGS_SCHEMA)"
            )
            connection.execSQL(
                "INSERT INTO profiles (id, name, position, active, serverId, $SETTINGS_LIST) " +
                    "SELECT 1, '', 1, 1, (SELECT id FROM servers WHERE selected = 1 LIMIT 1), $SETTINGS_LIST FROM settings WHERE id = 1"
            )
            connection.execSQL(
                "CREATE TABLE `app_routes` (`profileId` INTEGER NOT NULL, `packageName` TEXT NOT NULL, " +
                    "`connectionType` TEXT NOT NULL, `serverId` INTEGER, PRIMARY KEY(`profileId`, `packageName`), " +
                    "FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            connection.execSQL(
                "INSERT INTO app_routes (profileId, packageName, connectionType, serverId) " +
                    "SELECT 1, packageName, connectionType, serverId FROM apps"
            )
            connection.execSQL("ALTER TABLE apps DROP COLUMN connectionType")
            connection.execSQL("ALTER TABLE apps DROP COLUMN serverId")
            connection.execSQL(
                "CREATE TABLE `routing_rules_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `profileId` INTEGER NOT NULL, " +
                    "`type` TEXT NOT NULL, `value` TEXT NOT NULL, `target` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                    "`serverId` INTEGER, `app` TEXT, FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            connection.execSQL(
                "INSERT INTO routing_rules_new (id, profileId, type, value, target, position, serverId, app) " +
                    "SELECT id, 1, type, value, target, position, serverId, app FROM routing_rules"
            )
            connection.execSQL("DROP TABLE routing_rules")
            connection.execSQL("ALTER TABLE routing_rules_new RENAME TO routing_rules")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_routing_rules_profileId` ON `routing_rules` (`profileId`)")
            SETTINGS.forEach { connection.execSQL("ALTER TABLE settings DROP COLUMN $it") }
        }
    }

    private const val RUNS_WHOLE_GROUP =
        "SELECT s.groupId FROM servers s JOIN server_groups g ON g.id = s.groupId WHERE s.selected = 1 AND g.wholeGroup = 1 LIMIT 1"
    private const val KNOWN_SERVER = "(SELECT id FROM servers WHERE id = serverId)"

    private val MOVE_MAIN_SERVER_INTO_PROFILES = object : Migration(44, 45) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE `profiles_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uid` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`position` INTEGER NOT NULL, `active` INTEGER NOT NULL, `mainServerId` INTEGER, `mainGroupId` INTEGER, $SETTINGS_SCHEMA, " +
                    "FOREIGN KEY(`mainServerId`) REFERENCES `servers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                    "FOREIGN KEY(`mainGroupId`) REFERENCES `server_groups`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            connection.execSQL(
                "INSERT INTO profiles_new (id, uid, name, position, active, mainServerId, mainGroupId, $SETTINGS_LIST) " +
                    "SELECT id, lower(hex(randomblob(16))), name, position, active, " +
                    "CASE WHEN active = 0 THEN (SELECT s.id FROM servers s WHERE s.id = profiles.serverId) " +
                    "WHEN EXISTS ($RUNS_WHOLE_GROUP) THEN NULL " +
                    "ELSE (SELECT s.id FROM servers s WHERE s.selected = 1 ORDER BY s.id LIMIT 1) END, " +
                    "CASE WHEN active = 1 THEN ($RUNS_WHOLE_GROUP) END, $SETTINGS_LIST FROM profiles"
            )
            connection.execSQL("DROP TABLE profiles")
            connection.execSQL("ALTER TABLE profiles_new RENAME TO profiles")
            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_profiles_uid` ON `profiles` (`uid`)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_profiles_mainServerId` ON `profiles` (`mainServerId`)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_profiles_mainGroupId` ON `profiles` (`mainGroupId`)")

            connection.execSQL(
                "CREATE TABLE `app_routes_new` (`profileId` INTEGER NOT NULL, `packageName` TEXT NOT NULL, " +
                    "`connectionType` TEXT NOT NULL, `serverId` INTEGER, PRIMARY KEY(`profileId`, `packageName`), " +
                    "FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`serverId`) REFERENCES `servers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            connection.execSQL(
                "INSERT INTO app_routes_new (profileId, packageName, connectionType, serverId) " +
                    "SELECT profileId, packageName, connectionType, $KNOWN_SERVER FROM app_routes"
            )
            connection.execSQL("DROP TABLE app_routes")
            connection.execSQL("ALTER TABLE app_routes_new RENAME TO app_routes")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_app_routes_serverId` ON `app_routes` (`serverId`)")

            connection.execSQL(
                "CREATE TABLE `routing_rules_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `profileId` INTEGER NOT NULL, " +
                    "`type` TEXT NOT NULL, `value` TEXT NOT NULL, `target` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                    "`serverId` INTEGER, `app` TEXT, " +
                    "FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`serverId`) REFERENCES `servers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            connection.execSQL(
                "INSERT INTO routing_rules_new (id, profileId, type, value, target, position, serverId, app) " +
                    "SELECT id, profileId, type, value, target, position, $KNOWN_SERVER, app FROM routing_rules"
            )
            connection.execSQL("DROP TABLE routing_rules")
            connection.execSQL("ALTER TABLE routing_rules_new RENAME TO routing_rules")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_routing_rules_profileId` ON `routing_rules` (`profileId`)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_routing_rules_serverId` ON `routing_rules` (`serverId`)")

            connection.execSQL("ALTER TABLE servers DROP COLUMN selected")
        }
    }

    val ALL: Array<Migration> = arrayOf(MOVE_SETTINGS_INTO_PROFILES, MOVE_MAIN_SERVER_INTO_PROFILES)
}
