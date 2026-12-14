package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleTarget

enum class RuleSetGroup { SERVICES, ADS, TELEMETRY }

enum class RuleSetPreset(
    val group: RuleSetGroup,
    val url: String,
    val page: String,
    val target: RuleTarget,
    val kind: RuleSetKind? = null,
    val extra: List<RuleListSource> = emptyList()
) {
    YOUTUBE(RuleSetGroup.SERVICES, "$GEOSITE/youtube.mrs", "$GEOSITE_PAGE/youtube.list", RuleTarget.BYEDPI, RuleSetKind.DOMAIN),
    TELEGRAM(
        RuleSetGroup.SERVICES, "$GEOSITE/telegram.mrs", "$GEOSITE_PAGE/telegram.list", RuleTarget.VPN, RuleSetKind.DOMAIN,
        listOf(RuleListSource("$GEOIP/telegram.mrs", RuleSetKind.IPCIDR))
    ),
    DISCORD(RuleSetGroup.SERVICES, "$GEOSITE/discord.mrs", "$GEOSITE_PAGE/discord.list", RuleTarget.BYEDPI, RuleSetKind.DOMAIN),
    HAGEZI_LIGHT(RuleSetGroup.ADS, "$HAGEZI/light-onlydomains.txt", "$HAGEZI_PAGE#light", RuleTarget.BLOCK),
    HAGEZI_NORMAL(RuleSetGroup.ADS, "$HAGEZI/multi-onlydomains.txt", "$HAGEZI_PAGE#normal", RuleTarget.BLOCK),
    HAGEZI_PRO(RuleSetGroup.ADS, "$HAGEZI/pro-onlydomains.txt", "$HAGEZI_PAGE#pro", RuleTarget.BLOCK),
    OISD_SMALL(RuleSetGroup.ADS, "https://small.oisd.nl/domainswild", "https://oisd.nl", RuleTarget.BLOCK),
    XIAOMI(RuleSetGroup.TELEMETRY, "$HAGEZI/native.xiaomi-onlydomains.txt", "$HAGEZI_PAGE#native", RuleTarget.BLOCK),
    SAMSUNG(RuleSetGroup.TELEMETRY, "$HAGEZI/native.samsung-onlydomains.txt", "$HAGEZI_PAGE#native", RuleTarget.BLOCK);

    val source: RuleListSource get() = RuleListSource(url, kind)
    val sources: List<RuleListSource> get() = listOf(source) + extra

    companion object {
        fun of(url: String): RuleSetPreset? = entries.firstOrNull { it.url == url }

        fun extraOf(url: String): RuleSetPreset? = entries.firstOrNull { preset -> preset.extra.any { it.url == url } }
    }
}

private const val HAGEZI = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard"
private const val GEOSITE = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo/geosite"
private const val GEOIP = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo/geoip"
private const val HAGEZI_PAGE = "https://github.com/hagezi/dns-blocklists"
private const val GEOSITE_PAGE = "https://github.com/MetaCubeX/meta-rules-dat/blob/meta/geo/geosite"
