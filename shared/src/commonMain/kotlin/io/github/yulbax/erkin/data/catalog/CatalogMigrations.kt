package io.github.yulbax.erkin.data.catalog

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.vpn.core.RuleMatch

internal object CatalogMigrations {
    private const val HAGEZI = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard"
    private const val GEO = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo"
    private const val TELEGRAM = "telegram"
    private const val TELEGRAM_IP = "$GEO/geoip/telegram.mrs"
    private val SETS = listOf(
        "$GEO/geosite/youtube.mrs" to "youtube",
        "$GEO/geosite/telegram.mrs" to TELEGRAM,
        "$GEO/geosite/discord.mrs" to "discord",
        "$HAGEZI/light-onlydomains.txt" to "hagezi-light",
        "$HAGEZI/multi-onlydomains.txt" to "hagezi-normal",
        "$HAGEZI/pro-onlydomains.txt" to "hagezi-pro",
        "https://small.oisd.nl/domainswild" to "oisd-small",
        "$HAGEZI/native.xiaomi-onlydomains.txt" to "xiaomi",
        "$HAGEZI/native.samsung-onlydomains.txt" to "samsung"
    )
    private val SET_OF_URL = SETS.toMap()

    val RULE_SETS_FROM_CATALOG = object : Migration(46, 47) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("CREATE TABLE IF NOT EXISTS `catalog_sets` (`id` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            val ruleSet = RuleMatch.RULE_SET.wire
            val catalog = RuleMatch.CATALOG.wire
            SETS.forEachIndexed { order, (url, id) ->
                if (!connection.uses(url)) return@forEachIndexed
                connection.run("INSERT OR IGNORE INTO catalog_sets (id, addedAt) VALUES (?, ?)") {
                    bindText(1, id)
                    bindLong(2, order.toLong())
                }
                connection.run("UPDATE routing_rules SET type = ?, value = ? WHERE type = ? AND value = ?") {
                    bindText(1, catalog)
                    bindText(2, id)
                    bindText(3, ruleSet)
                    bindText(4, url)
                }
                connection.run("DELETE FROM rule_lists WHERE source = ?") { bindText(1, url) }
            }
            connection.run(
                "DELETE FROM routing_rules WHERE type = ? AND value = ? AND EXISTS (SELECT 1 FROM routing_rules AS merged " +
                    "WHERE merged.profileId = routing_rules.profileId AND merged.type = ? AND merged.value = ? AND merged.target = routing_rules.target " +
                    "AND merged.serverId IS routing_rules.serverId AND merged.app IS routing_rules.app)"
            ) {
                bindText(1, ruleSet)
                bindText(2, TELEGRAM_IP)
                bindText(3, catalog)
                bindText(4, TELEGRAM)
            }
            connection.run(
                "DELETE FROM rule_lists WHERE source = ? AND EXISTS (SELECT 1 FROM catalog_sets WHERE id = ?) " +
                    "AND NOT EXISTS (SELECT 1 FROM routing_rules WHERE type = ? AND value = ?)"
            ) {
                bindText(1, TELEGRAM_IP)
                bindText(2, TELEGRAM)
                bindText(3, ruleSet)
                bindText(4, TELEGRAM_IP)
            }
        }
    }

    fun upgraded(rules: List<RoutingRuleEntity>): List<RoutingRuleEntity> {
        val catalog = rules.map { rule ->
            SET_OF_URL[rule.value]?.takeIf { rule.type == RuleMatch.RULE_SET.wire }?.let { rule.copy(type = RuleMatch.CATALOG.wire, value = it) } ?: rule
        }
        return catalog.filterNot { rule ->
            rule.type == RuleMatch.RULE_SET.wire && rule.value == TELEGRAM_IP && catalog.any {
                it.type == RuleMatch.CATALOG.wire && it.value == TELEGRAM && it.target == rule.target && it.serverId == rule.serverId && it.app == rule.app
            }
        }
    }

    private fun SQLiteConnection.uses(url: String): Boolean =
        exists("SELECT 1 FROM rule_lists WHERE source = ?", url) ||
            exists("SELECT 1 FROM routing_rules WHERE type = '${RuleMatch.RULE_SET.wire}' AND value = ?", url)

    private fun SQLiteConnection.exists(sql: String, value: String): Boolean =
        prepare(sql).use { statement ->
            statement.bindText(1, value)
            statement.step()
        }

    private fun SQLiteConnection.run(sql: String, bind: SQLiteStatement.() -> Unit) {
        prepare(sql).use { statement ->
            statement.bind()
            statement.step()
        }
    }
}
