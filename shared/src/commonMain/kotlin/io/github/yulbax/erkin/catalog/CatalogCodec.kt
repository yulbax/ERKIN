package io.github.yulbax.erkin.catalog

import io.github.yulbax.erkin.data.byedpi.SiteHosts
import io.github.yulbax.erkin.data.server.ManagedList
import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

object CatalogCodec {
    const val MAX_BYTES = 1024L * 1024
    private const val MAX_NAME = 64
    private const val MAX_TEXT = 200
    private const val MAX_SOURCES = 8
    private const val MAX_STRATEGY = 512
    private const val HTTPS = "https://"
    private val LANGUAGE = Regex("^[a-z]{2}$")
    private val AUTHOR = Regex("^[A-Za-z0-9](-?[A-Za-z0-9]){0,38}$")
    private val STRATEGY = Regex("^[A-Za-z0-9 +,:.=/_{}-]+$")
    private val GEO_SOURCES = mapOf("geosite" to GeoRuleType.GEOSITE, "geoip" to GeoRuleType.GEOIP)
    private val json = Json { ignoreUnknownKeys = true }

    fun decode(text: String): Catalog? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val groups = root.array("groups").mapNotNull(::group).distinctBy { it.id }
        if (groups.isEmpty()) return null
        val groupIds = groups.mapTo(HashSet()) { it.id }
        return Catalog(
            revision = (root["revision"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 } ?: 0,
            groups = groups,
            ruleSets = root.array("ruleSets").mapNotNull { ruleSet(it, groupIds) }.distinctBy { it.id },
            siteLists = root.array("siteLists").mapNotNull(::siteList).distinctBy { it.id },
            strategies = root.array("strategies").mapNotNull(::strategy).distinct(),
            countries = (root["countries"] as? JsonObject).orEmpty().mapNotNull { (code, value) -> country(code, value) }.toMap()
        )
    }

    private fun group(element: JsonElement): CatalogGroup? {
        val entry = element as? JsonObject ?: return null
        val id = entry.text("id")?.takeIf(::isId) ?: return null
        val names = localized(entry["names"])?.takeIf { it.byLanguage.isNotEmpty() } ?: return null
        return CatalogGroup(id, names)
    }

    private fun ruleSet(element: JsonElement, groups: Set<String>): CatalogRuleSet? {
        val entry = element as? JsonObject ?: return null
        val sources = entry.array("sources").takeIf { it.size in 1..MAX_SOURCES }?.map(::source) ?: return null
        return CatalogRuleSet(
            id = entry.text("id")?.takeIf(::isId) ?: return null,
            group = entry.text("group")?.takeIf { it in groups } ?: return null,
            name = entry.text("name")?.takeIf { isLine(it, MAX_NAME) } ?: return null,
            target = entry.text("target")?.let { wire -> RuleTarget.entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) } } ?: return null,
            author = entry.text("author")?.takeIf(AUTHOR::matches) ?: return null,
            sources = sources.takeIf { null !in it }?.filterNotNull() ?: return null,
            page = entry.text("page")?.takeIf(::isHttps),
            description = localized(entry["description"])?.takeIf { it.byLanguage.isNotEmpty() },
            hidden = (entry["hidden"] as? JsonPrimitive)?.booleanOrNull == true
        )
    }

    private fun source(element: JsonElement): CatalogSource? {
        val entry = element as? JsonObject ?: return null
        entry.text("url")?.let { url ->
            val kind = RuleSetKind.fromBehavior(entry.text("kind")) ?: return null
            return CatalogSource.Remote(ManagedList(url, kind)).takeIf { isHttps(url) }
        }
        val (key, type) = GEO_SOURCES.entries.firstOrNull { it.key in entry } ?: return null
        val code = entry.text(key)?.trim()?.lowercase() ?: return null
        return CatalogSource.Geo(type, code).takeIf { type.need(code) != null }
    }

    private fun siteList(element: JsonElement): CatalogSiteList? {
        val entry = element as? JsonObject ?: return null
        val sites = entry.array("sites").mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(SiteHosts::normalize) }
            .distinct().take(SiteHosts.MAX_SITES)
        if (sites.isEmpty()) return null
        return CatalogSiteList(
            id = entry.text("id")?.takeIf(::isId) ?: return null,
            name = entry.text("name")?.takeIf { isLine(it, MAX_NAME) } ?: return null,
            sites = sites
        )
    }

    private fun strategy(element: JsonElement): String? =
        (element as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.length <= MAX_STRATEGY && STRATEGY.matches(it) }

    private fun country(code: String, value: JsonElement): Pair<String, String>? {
        val country = RuleValues.Country.normalize(code) ?: return null
        val category = (value as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() ?: return null
        return (country to category).takeIf { GeoRuleType.GEOSITE.need(category) != null }
    }

    private fun localized(element: JsonElement?): LocalizedText? {
        val entry = element as? JsonObject ?: return null
        return LocalizedText(
            entry.mapNotNull { (language, text) ->
                val value = (text as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                (language to value).takeIf { LANGUAGE.matches(language) && isLine(value, MAX_TEXT) }
            }.toMap()
        )
    }

    private fun isId(value: String): Boolean = RuleValues.CatalogId.normalize(value) == value

    private fun isLine(value: String, limit: Int): Boolean = value.isNotBlank() && value.length <= limit && '\n' !in value

    private fun isHttps(value: String): Boolean = value.startsWith(HTTPS) && RuleValues.Link.normalize(value) == value

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
}
