package io.github.yulbax.erkin.catalog

import io.github.yulbax.erkin.data.server.ManagedList
import io.github.yulbax.erkin.geodata.GeoNeed
import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget

data class LocalizedText(val byLanguage: Map<String, String>) {
    fun pick(language: String): String = byLanguage[language] ?: byLanguage[ENGLISH] ?: byLanguage.values.first()

    private companion object {
        const val ENGLISH = "en"
    }
}

data class CatalogGroup(val id: String, val names: LocalizedText)

sealed interface CatalogSource {
    data class Remote(val list: ManagedList) : CatalogSource

    data class Geo(val type: GeoRuleType, val code: String) : CatalogSource
}

data class CatalogRuleSet(
    val id: String,
    val group: String,
    val name: String,
    val target: RuleTarget,
    val author: String,
    val sources: List<CatalogSource>,
    val page: String? = null,
    val description: LocalizedText? = null,
    val hidden: Boolean = false
) {
    val lists: List<ManagedList> get() = sources.filterIsInstance<CatalogSource.Remote>().map { it.list }

    val geoNeeds: List<GeoNeed> get() = sources.filterIsInstance<CatalogSource.Geo>().mapNotNull { it.type.need(it.code) }

    val isPreset: Boolean get() = sources.isNotEmpty() && sources.all { it is CatalogSource.Geo }

    internal fun matches(query: String): Boolean =
        name.lowercase().contains(query) || sources.any { it is CatalogSource.Geo && query in it.code }
}

data class CatalogSiteList(val id: String, val name: String, val sites: List<String>)

data class Catalog(
    val revision: Long = 0,
    val groups: List<CatalogGroup> = emptyList(),
    val ruleSets: List<CatalogRuleSet> = emptyList(),
    val siteLists: List<CatalogSiteList> = emptyList(),
    val strategies: List<String> = emptyList(),
    val countries: Map<String, String> = emptyMap()
) {
    private val setsById = ruleSets.associateBy { it.id }
    private val siteListsById = siteLists.associateBy { it.id }

    fun ruleSet(id: String): CatalogRuleSet? = setsById[id]

    fun siteList(id: String?): CatalogSiteList? = id?.let(siteListsById::get)

    fun countrySites(code: String): String? = countries[code.uppercase()]

    fun offered(group: CatalogGroup): List<CatalogRuleSet> = shown(group).filterNot { it.isPreset }

    fun presets(group: CatalogGroup): List<CatalogRuleSet> = shown(group).filter { it.isPreset }

    val presetGroups: List<Pair<CatalogGroup, List<CatalogRuleSet>>>
        get() = groups.map { it to presets(it) }.filter { it.second.isNotEmpty() }

    fun lacks(match: RuleMatch, value: String): Boolean = match == RuleMatch.CATALOG && ruleSet(value) == null

    fun preset(match: RuleMatch, value: String): CatalogRuleSet? = ruleSet(value)?.takeIf { match == RuleMatch.CATALOG && it.isPreset }

    fun findPresets(query: String): List<Pair<CatalogGroup, List<CatalogRuleSet>>> {
        val wanted = query.trim().lowercase()
        return presetGroups.map { (group, sets) -> group to sets.filter { it.matches(wanted) } }.filter { it.second.isNotEmpty() }
    }

    private fun shown(group: CatalogGroup): List<CatalogRuleSet> =
        ruleSets.filter { it.group == group.id && !it.hidden }.sortedBy { it.name.lowercase() }
}
