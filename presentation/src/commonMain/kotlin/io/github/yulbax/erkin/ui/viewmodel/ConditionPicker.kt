package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogGroup
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoCode
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.vpn.core.RuleMatch

data class RuleCondition(val match: RuleMatch, val value: String)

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
}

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

    data class Presets(val state: PresetsState) : ConditionRow {
        override val key: String get() = "presets"
    }

    data class Kind(val kind: ConditionKind) : ConditionRow {
        override val key: String get() = "kind:${kind.name}"
    }

    data class Group(val group: CatalogGroup) : ConditionRow {
        override val key: String get() = "group:${group.id}"
    }

    data class Preset(val set: CatalogRuleSet, val checked: Boolean, val found: Boolean, val download: CatalogSetState?) : ConditionRow {
        override val key: String get() = "preset:${set.id}"
        val fetch: PresetFetch get() = PresetFetch.of(set, download)
    }

    data class CountryCode(val country: Country, val checked: Boolean, val found: Boolean) : ConditionRow {
        override val key: String get() = "country:${country.code}"
    }

    data class Network(val code: String, val checked: Boolean, val found: Boolean) : ConditionRow {
        override val key: String get() = "network:$code"
    }

    data class Site(val code: GeoCode, val checked: Boolean, val found: Boolean) : ConditionRow {
        override val key: String get() = "site:${code.name}"
    }

    data class Attribute(val code: GeoCode, val attribute: String?, val checked: Boolean) : ConditionRow {
        override val key: String get() = "attribute:${attribute.orEmpty()}"
        val condition: RuleCondition get() = RuleCondition(RuleMatch.GEOSITE, code.code(attribute))
    }

    data class MissingBase(val base: GeoBase) : ConditionRow {
        override val key: String get() = "missing:${base.wire}"
    }
}

class ConditionChoices(
    val current: RuleCondition?,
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
        ConditionRow.Preset(set, current == RuleCondition(RuleMatch.CATALOG, set.id), found, downloads[set.id])

    private fun country(country: Country, found: Boolean) =
        ConditionRow.CountryCode(country, current == RuleCondition(RuleMatch.COUNTRY, country.code), found)

    private fun network(code: String, found: Boolean) =
        ConditionRow.Network(code, current == RuleCondition(RuleMatch.GEOIP, code), found)

    private fun site(code: GeoCode, found: Boolean) = ConditionRow.Site(
        code,
        current?.match == RuleMatch.GEOSITE && current.value.substringBefore(GeoCode.ATTRIBUTE) == code.name,
        found
    )

    private fun attribute(code: GeoCode, attribute: String?) =
        ConditionRow.Attribute(code, attribute, current == RuleCondition(RuleMatch.GEOSITE, code.code(attribute)))

    private companion object {
        const val SITES_FOUND = 40
    }
}
