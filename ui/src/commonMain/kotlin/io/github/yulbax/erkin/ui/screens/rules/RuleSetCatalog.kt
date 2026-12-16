package io.github.yulbax.erkin.ui.screens.rules

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.intl.Locale
import io.github.yulbax.erkin.catalog.CatalogGroup
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.vpn.PendingRule
import java.net.URI
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val GeoBase.label: StringResource
    get() = when (this) {
        GeoBase.SITE -> Res.string.geo_base_site
        GeoBase.IP -> Res.string.geo_base_ip
        GeoBase.ASN -> Res.string.geo_base_asn
    }

@Composable
internal fun ruleSetName(url: String, state: RuleListState?): String {
    return state?.name ?: state?.title ?: linkName(url)
}

@Composable
internal fun CatalogGroup.title(): String = names.pick(Locale.current.language)

internal fun linkName(url: String): String {
    val uri = runCatching { URI(url) }.getOrNull() ?: return url
    return uri.path.orEmpty().substringAfterLast('/').ifEmpty { uri.host ?: url }
}

internal fun linkHost(url: String): String = runCatching { URI(url).host }.getOrNull() ?: url

private const val PENDING_NAMES_SHOWN = 2

@Composable
private fun PendingRule.name(): String = when (this) {
    is PendingRule.RuleList -> ruleSetName(url, null)
    is PendingRule.CatalogSet -> name
    is PendingRule.Country -> countryName(code)
    is PendingRule.GeoCode -> code
    is PendingRule.Subscription -> name.ifBlank { stringResource(Res.string.vpn_rules_subscription) }
}

@Composable
internal fun pendingRulesText(rules: List<PendingRule>): String {
    val names = rules.take(PENDING_NAMES_SHOWN).map { it.name() }.joinToString(", ")
    val rest = rules.size - PENDING_NAMES_SHOWN
    return if (rest > 0) stringResource(Res.string.vpn_rules_failed_more, names, rest) else names
}
