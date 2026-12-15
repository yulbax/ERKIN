package io.github.yulbax.erkin.data.geo

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleValues

internal object GeoMigrations {
    const val LEGACY_COUNTRY_URL_PREFIX = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo/geoip/"
    const val LEGACY_COUNTRY_URL_SUFFIX = ".mrs"

    val COUNTRY_RULES_ON_GEODATA = object : Migration(45, 46) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `geo_bases` (`base` TEXT NOT NULL, `codes` TEXT NOT NULL, `bytes` INTEGER NOT NULL, " +
                    "`etag` TEXT, `checkedAt` INTEGER NOT NULL, `failure` TEXT, `failureDetail` TEXT, PRIMARY KEY(`base`))"
            )
            val countries = countryLists(connection)
            countries.forEach { (url, code) ->
                connection.prepare("UPDATE routing_rules SET type = ?, value = ? WHERE type = ? AND value = ?").use { statement ->
                    statement.bindText(1, RuleMatch.COUNTRY.wire)
                    statement.bindText(2, code)
                    statement.bindText(3, RuleMatch.RULE_SET.wire)
                    statement.bindText(4, url)
                    statement.step()
                }
                connection.prepare("DELETE FROM rule_lists WHERE source = ?").use { statement ->
                    statement.bindText(1, url)
                    statement.step()
                }
            }
        }
    }

    private fun countryLists(connection: SQLiteConnection): Map<String, String> {
        val urls = mutableSetOf<String>()
        connection.prepare("SELECT value FROM routing_rules WHERE type = ? AND value LIKE ?").use { statement ->
            statement.bindText(1, RuleMatch.RULE_SET.wire)
            statement.bindText(2, "$LEGACY_COUNTRY_URL_PREFIX%")
            while (statement.step()) urls += statement.getText(0)
        }
        connection.prepare("SELECT source FROM rule_lists WHERE source LIKE ?").use { statement ->
            statement.bindText(1, "$LEGACY_COUNTRY_URL_PREFIX%")
            while (statement.step()) urls += statement.getText(0)
        }
        return urls.mapNotNull { url -> countryOf(url)?.let { url to it } }.toMap()
    }

    fun countryOf(url: String): String? =
        url.takeIf { it.startsWith(LEGACY_COUNTRY_URL_PREFIX) && it.endsWith(LEGACY_COUNTRY_URL_SUFFIX) }
            ?.removePrefix(LEGACY_COUNTRY_URL_PREFIX)?.removeSuffix(LEGACY_COUNTRY_URL_SUFFIX)
            ?.let(RuleValues.Country::normalize)
}
