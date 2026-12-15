package io.github.yulbax.erkin.ui.screens.rules

import androidx.compose.runtime.Composable
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.viewmodel.RuleSetGroup
import io.github.yulbax.erkin.ui.viewmodel.RuleSetPreset
import io.github.yulbax.erkin.vpn.PendingRule
import java.net.URI
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val RuleSetGroup.label: StringResource
    get() = when (this) {
        RuleSetGroup.SERVICES -> Res.string.rule_sets_group_services
        RuleSetGroup.ADS -> Res.string.rule_sets_group_ads
        RuleSetGroup.TELEMETRY -> Res.string.rule_sets_group_telemetry
    }

internal val RuleSetPreset.label: StringResource
    get() = when (this) {
        RuleSetPreset.YOUTUBE -> Res.string.rule_set_youtube
        RuleSetPreset.TELEGRAM -> Res.string.rule_set_telegram
        RuleSetPreset.DISCORD -> Res.string.rule_set_discord
        RuleSetPreset.HAGEZI_LIGHT -> Res.string.rule_set_hagezi_light
        RuleSetPreset.HAGEZI_NORMAL -> Res.string.rule_set_hagezi_normal
        RuleSetPreset.HAGEZI_PRO -> Res.string.rule_set_hagezi_pro
        RuleSetPreset.OISD_SMALL -> Res.string.rule_set_oisd_small
        RuleSetPreset.XIAOMI -> Res.string.rule_set_xiaomi
        RuleSetPreset.SAMSUNG -> Res.string.rule_set_samsung
    }

internal val GeoBase.label: StringResource
    get() = when (this) {
        GeoBase.SITE -> Res.string.geo_base_site
        GeoBase.IP -> Res.string.geo_base_ip
        GeoBase.ASN -> Res.string.geo_base_asn
    }

@Composable
internal fun ruleSetName(url: String, state: RuleListState?): String {
    state?.name?.let { return it }
    RuleSetPreset.of(url)?.let { return stringResource(it.label) }
    RuleSetPreset.extraOf(url)?.let { return "${stringResource(it.label)} ($IP_SUFFIX)" }
    return state?.title ?: linkName(url)
}

private const val IP_SUFFIX = "IP"

internal fun linkName(url: String): String {
    val uri = runCatching { URI(url) }.getOrNull() ?: return url
    return uri.path.orEmpty().substringAfterLast('/').ifEmpty { uri.host ?: url }
}

internal fun linkHost(url: String): String = runCatching { URI(url).host }.getOrNull() ?: url

private const val PENDING_NAMES_SHOWN = 2

@Composable
private fun PendingRule.name(): String = when (this) {
    is PendingRule.RuleList -> ruleSetName(url, null)
    is PendingRule.Country -> countryName(code)
    is PendingRule.Subscription -> name.ifBlank { stringResource(Res.string.vpn_rules_subscription) }
}

@Composable
internal fun pendingRulesText(rules: List<PendingRule>): String {
    val names = rules.take(PENDING_NAMES_SHOWN).map { it.name() }.joinToString(", ")
    val rest = rules.size - PENDING_NAMES_SHOWN
    return if (rest > 0) stringResource(Res.string.vpn_rules_failed_more, names, rest) else names
}
