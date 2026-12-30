package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogSource
import io.github.yulbax.erkin.geodata.GeoNeed
import io.github.yulbax.erkin.geodata.GeoRuleType

sealed interface RuleSource {
    data class Listed(val url: String, val kind: RuleSetKind?) : RuleSource

    data class Geo(val type: GeoRuleType, val code: String) : RuleSource {
        val need: GeoNeed? get() = type.need(code)
    }

    data class Plain(val match: RuleMatch, val value: String) : RuleSource

    companion object {
        fun of(condition: RuleCondition, catalog: Catalog): List<RuleSource> = when (condition.match) {
            RuleMatch.RULE_SET -> listOf(Listed(condition.value, null))
            RuleMatch.COUNTRY -> listOfNotNull(
                catalog.countrySites(condition.value)?.let { Geo(GeoRuleType.GEOSITE, it) },
                Geo(GeoRuleType.GEOIP, condition.value.lowercase())
            )
            RuleMatch.GEOSITE -> listOf(Geo(GeoRuleType.GEOSITE, condition.value))
            RuleMatch.GEOIP -> listOf(Geo(GeoRuleType.GEOIP, condition.value))
            RuleMatch.CATALOG -> catalog.ruleSet(condition.value)?.sources.orEmpty().map { source ->
                when (source) {
                    is CatalogSource.Remote -> Listed(source.list.url, source.list.kind)
                    is CatalogSource.Geo -> Geo(source.type, source.code)
                }
            }
            RuleMatch.DOMAIN_SUFFIX, RuleMatch.DOMAIN, RuleMatch.DOMAIN_KEYWORD, RuleMatch.IP_CIDR -> listOf(Plain(condition.match, condition.value))
        }
    }
}

sealed interface RulePart {
    val conditions: List<String>

    data class Listed(val url: String, val kinds: Set<RuleSetKind>) : RulePart {
        val providers: List<Pair<String, RuleSetKind>> get() = kinds.sorted().map { url to it }

        override val conditions: List<String> get() = providers.map { (url, kind) -> "$RULE_SET,${RuleLists.providerName(url, kind)}" }
    }

    data class Geo(val type: GeoRuleType, val code: String) : RulePart {
        override val conditions: List<String> get() = listOf("${type.mihomo},$code")
    }

    data class Plain(val match: RuleMatch, val value: String) : RulePart {
        override val conditions: List<String> get() = listOf("${match.mihomo},$value")
    }

    private companion object {
        const val RULE_SET = "RULE-SET"
    }
}

data class AppliedRule(val rule: RoutingRule, val parts: List<RulePart>) {
    val conditions: List<String> get() = parts.flatMap { it.conditions }
}
