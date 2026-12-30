package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogGroup
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoCode
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch

sealed interface ConditionPage {
    data object Kinds : ConditionPage
    data object Presets : ConditionPage
    data object Sites : ConditionPage
    data class Attributes(val code: GeoCode) : ConditionPage
    data object Countries : ConditionPage
    data object Networks : ConditionPage
    data object Manual : ConditionPage

    val parent: ConditionPage?
        get() = when (this) {
            Kinds -> null
            Presets, Sites, Countries, Networks, Manual -> Kinds
            is Attributes -> Sites
        }

    val searchable: Boolean get() = this != Manual

    companion object {
        fun of(condition: RuleCondition, catalog: Catalog): ConditionPage = when (condition.match) {
            RuleMatch.GEOSITE -> Sites
            RuleMatch.COUNTRY -> Countries
            RuleMatch.GEOIP -> Networks
            else -> if (catalog.preset(condition.match, condition.value) == null) Manual else Presets
        }
    }
}

val MANUAL_MATCHES = listOf(RuleMatch.DOMAIN_SUFFIX, RuleMatch.DOMAIN, RuleMatch.DOMAIN_KEYWORD, RuleMatch.IP_CIDR, RuleMatch.RULE_SET)

enum class PresetsState { AVAILABLE, LOADING, FAILED, NONE }

enum class ConditionKind(val page: ConditionPage) {
    SITES(ConditionPage.Sites),
    COUNTRIES(ConditionPage.Countries),
    NETWORKS(ConditionPage.Networks),
    MANUAL(ConditionPage.Manual)
}

data class Country(val code: String, val name: String)

sealed interface RuleOrigin {
    data class Preset(val group: CatalogGroup) : RuleOrigin
    data class Kind(val kind: ConditionKind) : RuleOrigin
    data class Typed(val match: RuleMatch) : RuleOrigin
    data object OwnList : RuleOrigin
    data object MissingPreset : RuleOrigin

    companion object {
        fun of(match: RuleMatch, value: String, catalog: Catalog): RuleOrigin = when (match) {
            RuleMatch.CATALOG -> catalog.ruleSet(value)?.let { set -> catalog.group(set.group)?.let(::Preset) ?: Typed(match) } ?: MissingPreset
            RuleMatch.GEOSITE -> Kind(ConditionKind.SITES)
            RuleMatch.COUNTRY -> Kind(ConditionKind.COUNTRIES)
            RuleMatch.GEOIP -> Kind(ConditionKind.NETWORKS)
            RuleMatch.RULE_SET -> OwnList
            RuleMatch.DOMAIN_SUFFIX, RuleMatch.DOMAIN, RuleMatch.DOMAIN_KEYWORD, RuleMatch.IP_CIDR -> Typed(match)
        }
    }
}

sealed interface ConditionRow {
    val key: String

    sealed interface Choice : ConditionRow {
        val condition: RuleCondition
        val checked: Boolean
    }

    data class Presets(val state: PresetsState) : ConditionRow {
        override val key: String get() = "presets"
    }

    data class Kind(val kind: ConditionKind) : ConditionRow {
        override val key: String get() = "kind:${kind.name}"
    }

    data class Group(val group: CatalogGroup) : ConditionRow {
        override val key: String get() = "group:${group.id}"
    }

    data class Preset(val set: CatalogRuleSet, override val checked: Boolean, val found: Boolean, val download: CatalogSetState?) : Choice {
        override val key: String get() = "preset:${set.id}"
        override val condition: RuleCondition get() = RuleCondition(RuleMatch.CATALOG, set.id)
        val fetch: PresetFetch get() = PresetFetch.of(set, download)
    }

    data class CountryCode(val country: Country, override val checked: Boolean, val found: Boolean) : Choice {
        override val key: String get() = "country:${country.code}"
        override val condition: RuleCondition get() = RuleCondition(RuleMatch.COUNTRY, country.code)
    }

    data class Network(val code: String, override val checked: Boolean, val found: Boolean) : Choice {
        override val key: String get() = "network:$code"
        override val condition: RuleCondition get() = RuleCondition(RuleMatch.GEOIP, code)
    }

    data class Site(val code: GeoCode, override val checked: Boolean, val found: Boolean) : Choice {
        override val key: String get() = "site:${code.name}"
        override val condition: RuleCondition get() = RuleCondition(RuleMatch.GEOSITE, code.name)
    }

    data class Attribute(val code: GeoCode, val attribute: String?, override val checked: Boolean) : Choice {
        override val key: String get() = "attribute:${attribute.orEmpty()}"
        override val condition: RuleCondition get() = RuleCondition(RuleMatch.GEOSITE, code.code(attribute))
    }

    data class MissingBase(val base: GeoBase) : ConditionRow {
        override val key: String get() = "missing:${base.wire}"
    }
}

class ConditionChoices(
    private val chosen: Set<RuleCondition>,
    val catalog: Catalog,
    val presetLoad: PresetLoad,
    val inventory: GeoInventory,
    val countries: List<Country>,
    val downloads: Map<String, CatalogSetState>
) {
    val sites: List<GeoCode>? = inventory.sites
    val networks: List<String>? = inventory.networks

    fun rows(page: ConditionPage, query: String): List<ConditionRow> {
        val wanted = query.trim().lowercase()
        return when (page) {
            ConditionPage.Kinds -> if (wanted.isEmpty()) kinds() else found(wanted)
            ConditionPage.Presets -> catalog.findPresets(wanted).flatMap { (group, sets) ->
                listOf(ConditionRow.Group(group)) + sets.map { preset(it, found = false) }
            }
            ConditionPage.Sites -> missing(GeoBase.SITE, sites) + matchingSites(wanted).map { site(it, found = false) }
            is ConditionPage.Attributes -> listOf(attribute(page.code, null)) +
                page.code.attributes.filter { wanted in it }.map { attribute(page.code, it) }
            ConditionPage.Countries -> matchingCountries(wanted).map { country(it, found = false) }
            ConditionPage.Networks -> missing(GeoBase.IP, networks) + matchingNetworks(wanted).map { network(it, found = false) }
            ConditionPage.Manual -> emptyList()
        }
    }

    private fun kinds(): List<ConditionRow> =
        listOf(ConditionRow.Presets(presetsState())) + ConditionKind.entries.map { ConditionRow.Kind(it) }

    private fun presetsState(): PresetsState = when {
        catalog.presetGroups.isNotEmpty() -> PresetsState.AVAILABLE
        presetLoad == PresetLoad.FAILED -> PresetsState.FAILED
        presetLoad == PresetLoad.LOADED -> PresetsState.NONE
        else -> PresetsState.LOADING
    }

    private fun found(wanted: String): List<ConditionRow> =
        catalog.findPresets(wanted).flatMap { it.second }.map { preset(it, found = true) } +
            matchingCountries(wanted).map { country(it, found = true) } +
            matchingNetworks(wanted).map { network(it, found = true) } +
            matchingSites(wanted).take(SITES_FOUND).map { site(it, found = true) }

    private fun matchingSites(wanted: String): List<GeoCode> = sites?.let { GeoCode.search(it, wanted) }.orEmpty()

    private fun matchingCountries(wanted: String): List<Country> =
        countries.filter { wanted.isEmpty() || wanted in it.name.lowercase() || wanted == it.code.lowercase() }

    private fun matchingNetworks(wanted: String): List<String> = networks.orEmpty().filter { wanted in it }

    private fun missing(base: GeoBase, codes: List<Any>?): List<ConditionRow> =
        if (codes == null) listOf(ConditionRow.MissingBase(base)) else emptyList()

    private fun preset(set: CatalogRuleSet, found: Boolean) =
        ConditionRow.Preset(set, RuleCondition(RuleMatch.CATALOG, set.id) in chosen, found, downloads[set.id])

    private fun country(country: Country, found: Boolean) =
        ConditionRow.CountryCode(country, RuleCondition(RuleMatch.COUNTRY, country.code) in chosen, found)

    private fun network(code: String, found: Boolean) =
        ConditionRow.Network(code, RuleCondition(RuleMatch.GEOIP, code) in chosen, found)

    private fun site(code: GeoCode, found: Boolean) = ConditionRow.Site(
        code,
        chosen.any { it.match == RuleMatch.GEOSITE && it.value.substringBefore(GeoCode.ATTRIBUTE) == code.name },
        found
    )

    private fun attribute(code: GeoCode, attribute: String?) =
        ConditionRow.Attribute(code, attribute, RuleCondition(RuleMatch.GEOSITE, code.code(attribute)) in chosen)

    private companion object {
        const val SITES_FOUND = 40
    }
}
