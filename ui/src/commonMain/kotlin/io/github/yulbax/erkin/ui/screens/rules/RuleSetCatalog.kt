package io.github.yulbax.erkin.ui.screens.rules

import androidx.compose.runtime.Composable
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.viewmodel.RuleSetGroup
import io.github.yulbax.erkin.ui.viewmodel.RuleSetPreset
import io.github.yulbax.erkin.vpn.core.RuleLists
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

@Composable
internal fun ruleSetName(url: String, state: RuleListState?): String {
    state?.name?.let { return it }
    RuleSetPreset.of(url)?.let { return stringResource(it.label) }
    RuleSetPreset.extraOf(url)?.let { return "${stringResource(it.label)} ($IP_SUFFIX)" }
    RuleLists.countryOf(url)?.let { return stringResource(Res.string.rule_set_country, countryName(it)) }
    return state?.title ?: linkName(url)
}

private const val IP_SUFFIX = "IP"

internal fun linkName(url: String): String {
    val uri = runCatching { URI(url) }.getOrNull() ?: return url
    return uri.path.orEmpty().substringAfterLast('/').ifEmpty { uri.host ?: url }
}

internal fun linkHost(url: String): String = runCatching { URI(url).host }.getOrNull() ?: url
