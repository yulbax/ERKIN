package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.cli.screens.formatBytes
import io.github.yulbax.erkin.cli.screens.formatDate
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListFailure
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleSetGroup
import io.github.yulbax.erkin.ui.viewmodel.RuleSetPreset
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
        RuleMatch.COUNTRY -> Text.rule_type_country_short
    }

internal val RuleMatch.example: Text
    get() = when (this) {
        RuleMatch.DOMAIN_SUFFIX -> Text.rule_example_suffix
        RuleMatch.DOMAIN -> Text.rule_example_domain
        RuleMatch.DOMAIN_KEYWORD -> Text.rule_example_keyword
        RuleMatch.IP_CIDR -> Text.rule_example_ip
        RuleMatch.RULE_SET -> Text.rule_set_choose
        RuleMatch.COUNTRY -> Text.rule_country_search
    }

internal val RuleSetGroup.label: Text
    get() = when (this) {
        RuleSetGroup.SERVICES -> Text.rule_sets_group_services
        RuleSetGroup.ADS -> Text.rule_sets_group_ads
        RuleSetGroup.TELEMETRY -> Text.rule_sets_group_telemetry
    }

internal val RuleSetPreset.label: Text
    get() = when (this) {
        RuleSetPreset.YOUTUBE -> Text.rule_set_youtube
        RuleSetPreset.TELEGRAM -> Text.rule_set_telegram
        RuleSetPreset.DISCORD -> Text.rule_set_discord
        RuleSetPreset.HAGEZI_LIGHT -> Text.rule_set_hagezi_light
        RuleSetPreset.HAGEZI_NORMAL -> Text.rule_set_hagezi_normal
        RuleSetPreset.HAGEZI_PRO -> Text.rule_set_hagezi_pro
        RuleSetPreset.OISD_SMALL -> Text.rule_set_oisd_small
        RuleSetPreset.XIAOMI -> Text.rule_set_xiaomi
        RuleSetPreset.SAMSUNG -> Text.rule_set_samsung
    }

internal fun ruleSetName(url: String, state: RuleListState?): String {
    state?.name?.let { return it }
    RuleSetPreset.of(url)?.let { return Tr(it.label) }
    RuleSetPreset.extraOf(url)?.let { return "${Tr(it.label)} ($IP_SUFFIX)" }
    return state?.title ?: linkName(url)
}

internal fun ruleValueName(match: RuleMatch, value: String, state: RuleListState?): String = when (match) {
    RuleMatch.RULE_SET -> ruleSetName(value, state)
    else -> match.display(value)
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

internal val GeoBase.label: Text
    get() = when (this) {
        GeoBase.SITE -> Text.geo_base_site
        GeoBase.IP -> Text.geo_base_ip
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
    is PendingRule.Country -> code
    is PendingRule.Subscription -> name.ifBlank { Tr(Text.vpn_rules_subscription) }
}

internal fun pendingRulesText(rules: List<PendingRule>): String {
    val names = rules.take(PENDING_NAMES_SHOWN).joinToString(", ") { it.name() }
    val rest = rules.size - PENDING_NAMES_SHOWN
    return if (rest > 0) Tr(Text.vpn_rules_failed_more, names, rest) else names
}

internal fun RuleListState.textColor(): UInt =
    if (!downloading && error != null) Theme.current.error else Theme.current.onSurfaceVariant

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

private const val IP_SUFFIX = "IP"
private const val MILLIS = 1000L
private const val PENDING_NAMES_SHOWN = 2
private const val GROUP_DIGITS = 3
