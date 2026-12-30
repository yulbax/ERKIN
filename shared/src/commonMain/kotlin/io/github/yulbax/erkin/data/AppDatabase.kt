package io.github.yulbax.erkin.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.immediateTransaction
import androidx.room.migration.Migration
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import io.github.yulbax.erkin.data.byedpi.ByeDpiArgsEntity
import io.github.yulbax.erkin.data.geo.GeoBaseDao
import io.github.yulbax.erkin.data.geo.GeoBaseEntity
import io.github.yulbax.erkin.data.geo.GeoMigrations
import io.github.yulbax.erkin.data.catalog.CatalogMigrations
import io.github.yulbax.erkin.data.catalog.CatalogSetDao
import io.github.yulbax.erkin.data.catalog.CatalogSetEntity
import io.github.yulbax.erkin.data.byedpi.ByeDpiHistoryDao
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteResultEntity
import io.github.yulbax.erkin.data.byedpi.SiteListDao
import io.github.yulbax.erkin.data.byedpi.SiteListEntity
import io.github.yulbax.erkin.data.server.ServerDao
import io.github.yulbax.erkin.data.server.SYNC_REMEMBERED_SQL
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.SubscriptionSchedule
import io.github.yulbax.erkin.data.server.ServerGroupDao
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.profile.ProfileDao
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileMigrations
import io.github.yulbax.erkin.data.profile.ProfileRows
import io.github.yulbax.erkin.data.rules.RoutingRuleDao
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.RuleConditionEntity
import io.github.yulbax.erkin.data.rules.RuleMigrations
import io.github.yulbax.erkin.data.rules.RuleListDao
import io.github.yulbax.erkin.data.rules.RuleListEntity
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.ServiceDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import io.github.yulbax.erkin.data.server.ProxyChain

@Database(
    entities = [AppEntity::class, AppRouteEntity::class, ProfileEntity::class, SettingsEntity::class, ServerEntity::class, RoutingRuleEntity::class, RuleConditionEntity::class, RuleListEntity::class, ServerGroupEntity::class, ByeDpiArgsEntity::class, ByeDpiSiteResultEntity::class, SiteListEntity::class, GeoBaseEntity::class, CatalogSetEntity::class],
    version = AppDatabase.VERSION,
    exportSchema = true
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun appDao(): AppDao
    abstract fun settingsDao(): SettingsDao
    abstract fun serverDao(): ServerDao
    abstract fun routingRuleDao(): RoutingRuleDao
    abstract fun ruleListDao(): RuleListDao
    abstract fun serverGroupDao(): ServerGroupDao
    abstract fun byeDpiHistoryDao(): ByeDpiHistoryDao
    abstract fun siteListDao(): SiteListDao
    abstract fun profileDao(): ProfileDao
    abstract fun geoBaseDao(): GeoBaseDao
    abstract fun catalogSetDao(): CatalogSetDao

    suspend fun <R> transaction(block: suspend () -> R): R =
        useWriterConnection { connection -> connection.immediateTransaction { block() } }

    companion object {
        const val FILE_NAME = "erkin.db"
        const val VERSION = 50

        fun isNewerThanThisBuild(database: Path): Boolean {
            if (SystemFileSystem.metadataOrNull(database)?.isRegularFile != true) return false
            val connection = BundledSQLiteDriver().open(database.toString())
            return try {
                connection.prepare("PRAGMA user_version").use { it.step() && it.getLong(0) > VERSION }
            } finally {
                connection.close()
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(
            object : Migration(1, 2) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN preferredFingerprint TEXT NOT NULL DEFAULT ''")
                }
            },
            object : Migration(2, 3) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN homeHintSeen INTEGER NOT NULL DEFAULT 0")
                    connection.execSQL("ALTER TABLE settings ADD COLUMN appsHintSeen INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(3, 4) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN routeAllTraffic INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(4, 5) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE apps ADD COLUMN path TEXT")
                }
            },
            object : Migration(5, 6) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN newAppsConnectionType TEXT NOT NULL DEFAULT ''")
                    connection.execSQL("UPDATE settings SET newAppsConnectionType = 'VPN' WHERE routeAllTraffic = 1")
                    connection.execSQL("ALTER TABLE settings DROP COLUMN routeAllTraffic")
                }
            },
            object : Migration(6, 7) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE profiles ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
                    connection.execSQL("UPDATE profiles SET position = id")
                }
            },
            object : Migration(7, 8) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `routing_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`type` TEXT NOT NULL, `value` TEXT NOT NULL, `target` TEXT NOT NULL, `position` INTEGER NOT NULL)"
                    )
                }
            },
            object : Migration(8, 9) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN rulesHintSeen INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(9, 10) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN blockQuic INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(10, 11) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN chainsHintSeen INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(11, 12) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `rule_lists` (`source` TEXT NOT NULL, `title` TEXT, " +
                            "`entries` INTEGER NOT NULL, `failure` TEXT, `failureDetail` TEXT, PRIMARY KEY(`source`))"
                    )
                }
            },
            object : Migration(12, 13) {
                override fun migrate(connection: SQLiteConnection) {
                    val ruleSet = RuleMatch.RULE_SET.wire
                    val countryUrl = "'${GeoMigrations.LEGACY_COUNTRY_URL_PREFIX}' || lower(value) || '${GeoMigrations.LEGACY_COUNTRY_URL_SUFFIX}'"
                    val country = LegacyRule.LEGACY_COUNTRY
                    val list = LegacyRule.LEGACY_LIST
                    connection.execSQL("ALTER TABLE rule_lists ADD COLUMN name TEXT")
                    connection.execSQL("ALTER TABLE rule_lists ADD COLUMN kind TEXT")
                    connection.execSQL(
                        "INSERT OR IGNORE INTO rule_lists (source, entries) " +
                            "SELECT $countryUrl, 0 FROM routing_rules WHERE type = '$country'"
                    )
                    connection.execSQL("INSERT OR IGNORE INTO rule_lists (source, entries) SELECT value, 0 FROM routing_rules WHERE type = '$list'")
                    connection.execSQL(
                        "UPDATE rule_lists SET kind = '${RuleSetKind.IPCIDR.behavior}' " +
                            "WHERE source LIKE '${GeoMigrations.LEGACY_COUNTRY_URL_PREFIX}%'"
                    )
                    connection.execSQL("UPDATE routing_rules SET type = '$ruleSet', value = $countryUrl WHERE type = '$country'")
                    connection.execSQL("UPDATE routing_rules SET type = '$ruleSet' WHERE type = '$list'")
                }
            },
            object : Migration(13, 14) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `subscriptions` (`url` TEXT NOT NULL, `name` TEXT, `title` TEXT, " +
                            "`upload` INTEGER, `download` INTEGER, `total` INTEGER, `expire` INTEGER, " +
                            "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`url`))"
                    )
                }
            },
            object : Migration(14, 15) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE subscriptions ADD COLUMN currentId INTEGER")
                }
            },
            object : Migration(15, 16) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE `subscriptions_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, " +
                            "`name` TEXT, `title` TEXT, `upload` INTEGER, `download` INTEGER, `total` INTEGER, `expire` INTEGER, " +
                            "`updatedAt` INTEGER NOT NULL, `currentId` INTEGER)"
                    )
                    connection.execSQL(
                        "INSERT INTO subscriptions_new (url, name, title, upload, download, total, expire, updatedAt, currentId) " +
                            "SELECT url, name, title, upload, download, total, expire, updatedAt, currentId FROM subscriptions"
                    )
                    connection.execSQL(
                        "INSERT INTO subscriptions_new (url, updatedAt) SELECT DISTINCT subscriptionUrl, 0 FROM profiles " +
                            "WHERE subscriptionUrl != '' AND subscriptionUrl NOT IN (SELECT url FROM subscriptions_new)"
                    )
                    connection.execSQL("DROP TABLE subscriptions")
                    connection.execSQL("ALTER TABLE subscriptions_new RENAME TO subscriptions")
                    connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_subscriptions_url` ON `subscriptions` (`url`)")
                    connection.execSQL(
                        "CREATE TABLE `profiles_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                            "`type` TEXT NOT NULL, `link` TEXT NOT NULL, `outboundJson` TEXT NOT NULL, `selected` INTEGER NOT NULL, " +
                            "`subscriptionId` INTEGER, `position` INTEGER NOT NULL, FOREIGN KEY(`subscriptionId`) " +
                            "REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                    )
                    connection.execSQL(
                        "INSERT INTO profiles_new (id, name, type, link, outboundJson, selected, subscriptionId, position) " +
                            "SELECT p.id, p.name, p.type, p.link, p.outboundJson, p.selected, s.id, p.position FROM profiles p " +
                            "LEFT JOIN subscriptions s ON s.url = p.subscriptionUrl"
                    )
                    connection.execSQL("DROP TABLE profiles")
                    connection.execSQL("ALTER TABLE profiles_new RENAME TO profiles")
                    connection.execSQL("CREATE INDEX IF NOT EXISTS `index_profiles_subscriptionId` ON `profiles` (`subscriptionId`)")
                }
            },
            object : Migration(16, 17) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN sortServersByPing INTEGER NOT NULL DEFAULT 1")
                }
            },
            object : Migration(17, 18) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE apps ADD COLUMN serverId INTEGER DEFAULT NULL")
                }
            },
            object : Migration(18, 19) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `pending_apps` (`packageName` TEXT NOT NULL, " +
                            "`connectionType` TEXT NOT NULL, `serverId` INTEGER, PRIMARY KEY(`packageName`))"
                    )
                }
            },
            object : Migration(19, 20) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN byeDpiDnsAddress TEXT NOT NULL DEFAULT '1.1.1.1'")
                    connection.execSQL("ALTER TABLE settings ADD COLUMN byeDpiDnsTransport TEXT NOT NULL DEFAULT 'tls'")
                }
            },
            object : Migration(20, 21) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `byedpi_args` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`args` TEXT NOT NULL, `name` TEXT NOT NULL, `pinned` INTEGER NOT NULL, `lastUsedAt` INTEGER NOT NULL)"
                    )
                    connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_byedpi_args_args` ON `byedpi_args` (`args`)")
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `byedpi_site_results` (`argsId` INTEGER NOT NULL, `network` TEXT NOT NULL, " +
                            "`host` TEXT NOT NULL, `siteGroup` TEXT NOT NULL, `reachable` INTEGER NOT NULL, `testedAt` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`argsId`, `network`, `host`), FOREIGN KEY(`argsId`) REFERENCES `byedpi_args`(`id`) " +
                            "ON UPDATE NO ACTION ON DELETE CASCADE )"
                    )
                    connection.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_byedpi_site_results_argsId` ON `byedpi_site_results` (`argsId`)"
                    )
                }
            },
            object : Migration(21, 22) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE settings ADD COLUMN tunnelDirectApps INTEGER NOT NULL DEFAULT 0")
                }
            },
            object : Migration(22, 23) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE routing_rules ADD COLUMN serverId INTEGER DEFAULT NULL")
                }
            },
            object : Migration(23, 24) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE routing_rules ADD COLUMN app TEXT DEFAULT NULL")
                }
            },
            object : Migration(24, 25) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `byedpi_site_lists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`preset` TEXT, `name` TEXT, `sites` TEXT, `active` INTEGER NOT NULL)"
                    )
                    connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_byedpi_site_lists_preset` ON `byedpi_site_lists` (`preset`)")
                    SITE_LISTS_AT_25.forEach { preset ->
                        val active = if (preset in ACTIVE_SITE_LISTS_AT_25) 1 else 0
                        connection.execSQL("INSERT OR IGNORE INTO byedpi_site_lists (preset, active) VALUES ('$preset', $active)")
                    }
                }
            }
        )

        private val SITE_LISTS_AT_25 = listOf("youtube", "googlevideo", "discord", "telegram", "social", "cloudflare", "general", "turkiye")
        private val ACTIVE_SITE_LISTS_AT_25 = setOf("youtube", "googlevideo")

        private val HIDDEN_SERVERS_MIGRATION = object : Migration(28, 29) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE profiles ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val SERVER_SORT_MIGRATION = object : Migration(29, 30) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE settings ADD COLUMN serverSort TEXT NOT NULL DEFAULT 'ping'")
                connection.execSQL("UPDATE settings SET serverSort = 'manual' WHERE sortServersByPing = 0")
                connection.execSQL("ALTER TABLE settings DROP COLUMN sortServersByPing")
            }
        }

        private val HOME_CARD_MIGRATION = object : Migration(30, 31) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE settings ADD COLUMN homeCardPosition TEXT NOT NULL DEFAULT 'top'")
            }
        }

        private val SEARCH_SNI_MIGRATION = object : Migration(31, 32) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE settings ADD COLUMN byeDpiSearchSni TEXT NOT NULL DEFAULT ''")
            }
        }

        private val SUBSCRIPTION_NOTES_MIGRATION = object : Migration(32, 33) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN supportUrl TEXT")
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN pageUrl TEXT")
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN announce TEXT")
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN updateHours INTEGER")
            }
        }

        private val SUBSCRIPTION_RULES_MIGRATION = object : Migration(33, 34) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN rules TEXT")
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN rulesEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val THEME_MODE_MIGRATION = object : Migration(34, 35) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE settings ADD COLUMN themeMode TEXT NOT NULL DEFAULT 'system'")
            }
        }

        private val WHOLE_GROUP_MIGRATION = object : Migration(35, 36) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE server_groups ADD COLUMN wholeGroup INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val SUBSCRIPTION_COPIES_MIGRATION = object : Migration(36, 37) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("DROP INDEX IF EXISTS `index_server_groups_url`")
                connection.execSQL("CREATE INDEX IF NOT EXISTS `index_server_groups_url` ON `server_groups` (`url`)")
            }
        }

        private fun inheritedChannelsMigration(channels: PlatformChannels?) = object : Migration(48, 49) {
            override fun migrate(connection: SQLiteConnection) {
                if (channels?.inherits != true) return
                val newApps = "COALESCE(NULLIF((SELECT newAppsConnectionType FROM profiles WHERE profiles.id = app_routes.profileId), ''), " +
                    "'${channels.newApps.wire}')"
                connection.execSQL(
                    "DELETE FROM app_routes WHERE connectionType = $newApps AND NOT (connectionType = 'VPN' AND serverId IS NOT NULL)"
                )
            }
        }

        private val SUBSCRIPTION_INTERVAL_MIGRATION = object : Migration(47, 48) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE settings ADD COLUMN subscriptionUpdateHours INTEGER NOT NULL DEFAULT ${SubscriptionSchedule.DEFAULT_HOURS}"
                )
            }
        }

        private val MISSES_TO_SWITCH_MIGRATION = object : Migration(37, 38) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE settings ADD COLUMN missesToSwitch INTEGER NOT NULL DEFAULT ${ServerProbePolicy.MISSES_TO_SWITCH}"
                )
            }
        }

        private val SYSTEM_RESOLVER_MIGRATION = object : Migration(38, 39) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE settings DROP COLUMN showSystemApps")
                val stored = connection.prepare("SELECT id, dnsDirect FROM settings").use { row ->
                    buildList { while (row.step()) add(row.getLong(0) to row.getText(1)) }
                }
                connection.prepare("UPDATE settings SET dnsDirect = ? WHERE id = ?").use { update ->
                    stored.forEach { (id, dns) ->
                        update.bindText(1, ServiceDns.withSystem(dns))
                        update.bindLong(2, id)
                        update.step()
                        update.reset()
                    }
                }
            }
        }

        private val BALANCER_MODE_MIGRATION = object : Migration(39, 40) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE settings ADD COLUMN balancerMode TEXT NOT NULL DEFAULT '${BalancerMode.DEFAULT.wire}'"
                )
            }
        }

        private val CHAIN_ORDER_MIGRATION = object : Migration(40, 41) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE profiles ADD COLUMN chainPosition INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("UPDATE profiles SET chainPosition = position WHERE type = '${ProxyChain.TYPE}'")
            }
        }

        private val PALETTE_MIGRATION = object : Migration(41, 42) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE settings ADD COLUMN palette TEXT NOT NULL DEFAULT '${Palette.DEFAULT.wire}'")
            }
        }

        private val SERVERS_TABLE_MIGRATION = object : Migration(42, 43) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE profiles RENAME TO servers")
                connection.execSQL("DROP INDEX IF EXISTS `index_profiles_groupId`")
                connection.execSQL("CREATE INDEX IF NOT EXISTS `index_servers_groupId` ON `servers` (`groupId`)")
            }
        }

        fun migrations(appsCanBypass: Boolean, channels: PlatformChannels? = null): Array<Migration> =
            MIGRATIONS + bypassMigration(appsCanBypass) + SERVER_GROUPS_MIGRATION + PENDING_APPS_MIGRATION +
                HIDDEN_SERVERS_MIGRATION + SERVER_SORT_MIGRATION + HOME_CARD_MIGRATION + SEARCH_SNI_MIGRATION +
                SUBSCRIPTION_NOTES_MIGRATION + SUBSCRIPTION_RULES_MIGRATION + THEME_MODE_MIGRATION +
                WHOLE_GROUP_MIGRATION + SUBSCRIPTION_COPIES_MIGRATION + MISSES_TO_SWITCH_MIGRATION + SYSTEM_RESOLVER_MIGRATION + BALANCER_MODE_MIGRATION +
                CHAIN_ORDER_MIGRATION + PALETTE_MIGRATION + SERVERS_TABLE_MIGRATION + ProfileMigrations.ALL + GeoMigrations.COUNTRY_RULES_ON_GEODATA +
                CatalogMigrations.RULE_SETS_FROM_CATALOG + SUBSCRIPTION_INTERVAL_MIGRATION + inheritedChannelsMigration(channels) +
                RuleMigrations.CONDITIONS_TABLE

        private fun bypassMigration(appsCanBypass: Boolean) = object : Migration(25, 26) {
            override fun migrate(connection: SQLiteConnection) {
                if (appsCanBypass) {
                    val excluded = "connectionType = 'DIRECT' AND IFNULL((SELECT tunnelDirectApps FROM settings LIMIT 1), 0) = 0 " +
                        "AND packageName NOT IN (SELECT app FROM routing_rules WHERE app IS NOT NULL)"
                    connection.execSQL("UPDATE apps SET connectionType = 'BYPASS' WHERE $excluded")
                    connection.execSQL("UPDATE pending_apps SET connectionType = 'BYPASS' WHERE $excluded")
                    connection.execSQL("UPDATE settings SET newAppsConnectionType = 'BYPASS' WHERE newAppsConnectionType = 'DIRECT' AND tunnelDirectApps = 0")
                }
                connection.execSQL("ALTER TABLE settings DROP COLUMN tunnelDirectApps")
            }
        }

        private val SERVER_GROUPS_MIGRATION = object : Migration(26, 27) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE `server_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT, `name` TEXT, " +
                        "`title` TEXT, `upload` INTEGER, `download` INTEGER, `total` INTEGER, `expire` INTEGER, " +
                        "`updatedAt` INTEGER NOT NULL, `currentId` INTEGER)"
                )
                connection.execSQL(
                    "INSERT INTO server_groups (id, url, name, title, upload, download, total, expire, updatedAt, currentId) " +
                        "SELECT id, url, name, title, upload, download, total, expire, updatedAt, currentId FROM subscriptions"
                )
                connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_server_groups_url` ON `server_groups` (`url`)")
                connection.execSQL(
                    "CREATE TABLE `profiles_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, `link` TEXT NOT NULL, `outboundJson` TEXT NOT NULL, `selected` INTEGER NOT NULL, " +
                        "`groupId` INTEGER, `position` INTEGER NOT NULL, FOREIGN KEY(`groupId`) " +
                        "REFERENCES `server_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                connection.execSQL(
                    "INSERT INTO profiles_new (id, name, type, link, outboundJson, selected, groupId, position) " +
                        "SELECT id, name, type, link, outboundJson, selected, subscriptionId, position FROM profiles"
                )
                connection.execSQL("DROP TABLE profiles")
                connection.execSQL("ALTER TABLE profiles_new RENAME TO profiles")
                connection.execSQL("CREATE INDEX IF NOT EXISTS `index_profiles_groupId` ON `profiles` (`groupId`)")
                connection.execSQL("DROP TABLE subscriptions")
            }
        }

        private val PENDING_APPS_MIGRATION = object : Migration(27, 28) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "INSERT OR IGNORE INTO apps (packageName, name, isSystemApp, connectionType, path, serverId) " +
                        "SELECT packageName, packageName, 0, connectionType, NULL, serverId FROM pending_apps"
                )
                connection.execSQL("DROP TABLE pending_apps")
            }
        }

        fun build(builder: Builder<AppDatabase>, appsCanBypass: Boolean, channels: PlatformChannels? = null): AppDatabase =
            builder
                .addMigrations(*migrations(appsCanBypass, channels))
                .addCallback(object : Callback() {
                    override fun onOpen(connection: SQLiteConnection) {
                        connection.execSQL(SYNC_REMEMBERED_SQL)
                        ProfileRows.ensureActive(connection)
                    }
                })
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}

@Suppress("KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
