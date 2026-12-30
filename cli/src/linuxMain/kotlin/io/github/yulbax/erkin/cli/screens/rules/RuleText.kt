package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.ui.viewmodel.ruleTitle
import io.github.yulbax.erkin.ui.viewmodel.listState
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.cli.screens.formatBytes
import io.github.yulbax.erkin.cli.screens.formatDate
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogGroup
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.catalog.CatalogSource
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListFailure
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.ConditionKind
import io.github.yulbax.erkin.ui.viewmodel.PresetFetch
import io.github.yulbax.erkin.ui.viewmodel.RuleOrigin
import io.github.yulbax.erkin.vpn.PendingRule
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget

internal val TARGET_ORDER = listOf(RuleTarget.BLOCK, RuleTarget.DIRECT, RuleTarget.BYEDPI, RuleTarget.VPN)

internal val RuleMatch.shortLabel: Text
    get() = when (this) {
        RuleMatch.DOMAIN_SUFFIX -> Text.rule_type_suffix_short
        RuleMatch.DOMAIN -> Text.rule_type_domain_short
        RuleMatch.DOMAIN_KEYWORD -> Text.rule_type_keyword_short
        RuleMatch.IP_CIDR -> Text.rule_type_ip_short
        RuleMatch.RULE_SET -> Text.rule_type_set_short
        RuleMatch.CATALOG -> Text.rule_type_set_short
        RuleMatch.COUNTRY -> Text.rule_type_country_short
        RuleMatch.GEOSITE -> Text.rule_type_geosite_short
        RuleMatch.GEOIP -> Text.rule_type_geoip_short
    }

internal val RuleMatch.example: Text
    get() = when (this) {
        RuleMatch.DOMAIN_SUFFIX -> Text.rule_example_suffix
        RuleMatch.DOMAIN -> Text.rule_example_domain
        RuleMatch.DOMAIN_KEYWORD -> Text.rule_example_keyword
        RuleMatch.IP_CIDR -> Text.rule_example_ip
        RuleMatch.RULE_SET -> Text.rule_set_choose
        RuleMatch.CATALOG -> Text.rule_set_choose
        RuleMatch.COUNTRY -> Text.rule_country_search
        RuleMatch.GEOSITE -> Text.geo_search_site
        RuleMatch.GEOIP -> Text.geo_search_network
    }

internal fun ruleSetName(url: String, state: RuleListState?): String = state?.name ?: state?.title ?: linkName(url)

internal fun CatalogGroup.title(): String = names.pick(Tr.language)

internal fun RuleCondition.name(ruleSets: Map<String, RuleListState>, catalog: Catalog): String = when (match) {
    RuleMatch.RULE_SET -> ruleSetName(value, ruleSets[value])
    RuleMatch.CATALOG -> catalog.ruleSet(value)?.name ?: value
    else -> match.display(value)
}

internal fun RuleCondition.description(ruleSets: Map<String, RuleListState>, catalog: Catalog): String =
    listState(ruleSets)?.takeIf { it.failed }?.text() ?: RuleOrigin.of(match, value, catalog).text()

internal fun RoutingRule.title(ruleSets: Map<String, RuleListState>, catalog: Catalog): String = ruleTitle(conditions.map { it.name(ruleSets, catalog) })

internal fun presetParts(set: CatalogRuleSet): String = set.sources.filterIsInstance<CatalogSource.Geo>().joinToString(", ") { source ->
    val type = when (source.type) {
        GeoRuleType.GEOSITE -> Tr(Text.rule_type_geosite_short)
        GeoRuleType.GEOIP -> Tr(Text.rule_type_geoip_short)
        GeoRuleType.SRC_GEOIP, GeoRuleType.IP_ASN, GeoRuleType.SRC_IP_ASN -> source.type.mihomo
    }
    "$type ${source.code}"
}

internal val ConditionKind.title: Text
    get() = when (this) {
        ConditionKind.SITES -> Text.rule_type_geosite_short
        ConditionKind.COUNTRIES -> Text.rule_type_geoip_short
        ConditionKind.NETWORKS -> Text.geo_networks
        ConditionKind.MANUAL -> Text.rule_manual
    }

internal fun RuleOrigin.text(): String = when (this) {
    is RuleOrigin.Preset -> group.title()
    is RuleOrigin.Kind -> Tr(kind.title)
    is RuleOrigin.Typed -> Tr(match.shortLabel)
    RuleOrigin.OwnList -> Tr(Text.rule_set_own_link)
    RuleOrigin.MissingPreset -> Tr(Text.rule_catalog_missing)
}

internal fun presetFetchNote(set: CatalogRuleSet, state: CatalogSetState?): String? = when (PresetFetch.of(set, state)) {
    PresetFetch.NONE -> null
    PresetFetch.ON_PICK -> "${Tr(Text.rule_preset_list)} · ${Tr(Text.rule_preset_on_pick)}"
    PresetFetch.DOWNLOADING, PresetFetch.READY -> "${Tr(Text.rule_preset_list)} · ${state.text()}"
}

internal fun linkName(url: String): String = url.substringBefore('?').substringAfterLast('/').ifEmpty { linkHost(url) }

internal fun linkHost(url: String): String = url.substringAfter("://").substringBefore('/').ifEmpty { url }

internal fun RuleListState.text(): String {
    val error = error
    val installed = installed
    return when {
        downloading -> Tr(Text.rule_list_downloading)
        error != null && installed != null -> Tr(Text.rule_list_stale, error.text(), formatDate(installed.updatedAt / MILLIS))
        error != null -> error.text()
        installed != null -> Tr(Text.rule_list_entries, grouped(entries), formatDate(installed.updatedAt / MILLIS))
        else -> Tr(Text.rule_list_missing)
    }
}

internal fun CatalogSetState?.text(): String = when {
    this == null -> Tr(Text.rule_list_missing)
    downloading -> Tr(Text.rule_list_downloading)
    ready -> {
        val date = updatedAt?.let { formatDate(it / MILLIS) }.orEmpty()
        entries?.let { Tr(Text.rule_list_entries, grouped(it), date) } ?: date
    }
    else -> Tr(Text.rule_list_missing)
}

internal val GeoBase.label: Text
    get() = when (this) {
        GeoBase.SITE -> Text.rule_type_geosite_short
        GeoBase.IP -> Text.rule_type_geoip_short
        GeoBase.ASN -> Text.geo_base_asn
    }

internal fun GeoBaseState.text(): String {
    val error = error
    val updatedAt = updatedAt
    return when {
        downloading -> Tr(Text.rule_list_downloading)
        error != null -> error.text()
        updatedAt != null -> Tr(Text.geo_base_info, formatBytes(bytes), formatDate(updatedAt / MILLIS))
        else -> Tr(Text.rule_list_missing)
    }
}

internal fun GeoBaseState.textColor(): UInt =
    if (!downloading && error != null) Theme.current.error else Theme.current.onSurfaceVariant

private fun PendingRule.name(): String = when (this) {
    is PendingRule.RuleList -> ruleSetName(url, null)
    is PendingRule.CatalogSet -> name
    is PendingRule.Country -> code
    is PendingRule.GeoCode -> code
    is PendingRule.Subscription -> name.ifBlank { Tr(Text.vpn_rules_subscription) }
}

internal fun pendingRulesText(rules: List<PendingRule>): String {
    val names = rules.take(PENDING_NAMES_SHOWN).joinToString(", ") { it.name() }
    val rest = rules.size - PENDING_NAMES_SHOWN
    return if (rest > 0) Tr(Text.vpn_rules_failed_more, names, rest) else names
}

internal fun RuleListState.textColor(): UInt =
    if (failed) Theme.current.error else Theme.current.onSurfaceVariant

internal fun RuleListError.text(): String = when (failure) {
    RuleListFailure.DOWNLOAD -> Tr(Text.rule_list_failed_download, detail.orEmpty())
    RuleListFailure.NOT_A_LIST -> Tr(Text.rule_list_failed_not_a_list)
    RuleListFailure.EMPTY -> Tr(Text.rule_list_failed_empty)
    RuleListFailure.CORRUPT -> Tr(Text.rule_list_failed_corrupt)
    RuleListFailure.WRONG_KIND -> Tr(Text.rule_list_failed_wrong_kind)
    RuleListFailure.TOO_LARGE -> Tr(Text.rule_list_failed_too_large)
    RuleListFailure.SAVE -> Tr(Text.rule_list_failed_save, detail.orEmpty())
}

private fun grouped(number: Long): String = number.toString().reversed().chunked(GROUP_DIGITS).joinToString(",").reversed()

private const val MILLIS = 1000L
private const val PENDING_NAMES_SHOWN = 2
private const val GROUP_DIGITS = 3
