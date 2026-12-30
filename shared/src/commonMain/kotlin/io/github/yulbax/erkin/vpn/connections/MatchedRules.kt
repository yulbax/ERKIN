package io.github.yulbax.erkin.vpn.connections

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.data.server.AppliedSubscriptionRules
import io.github.yulbax.erkin.data.server.SubscriptionRule
import io.github.yulbax.erkin.data.server.SubscriptionRules
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RulePart
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleSource
import io.github.yulbax.erkin.vpn.core.RuleValues

data class CoreRule(val type: String, val payload: String)

sealed interface MatchedRule {
    data class Own(val rule: RoutingRule, val condition: RuleCondition) : MatchedRule

    data class Subscription(val rule: SubscriptionRule) : MatchedRule
}

class RuleIndex(own: List<RoutingRule>, subscriptions: List<AppliedSubscriptionRules>, catalog: Catalog) {
    private val ownConditions = own.flatMap { rule -> rule.conditions.map { MatchedRule.Own(rule, it) to conditionsOf(it, catalog) } }
    private val subscriptionConditions = subscriptions.flatMap { applied ->
        applied.rules.rules.map { rule ->
            rule to CoreCondition.parse(rule.conditionWith { SubscriptionRules.providerName(applied.groupId, it) })
        }
    }

    fun match(rule: CoreRule, app: String): MatchedRule? {
        val conditions = CoreCondition.parse(rule.type, rule.payload)
        val (processes, rest) = conditions.partition { it.isProcess }
        val forApp = processes.isNotEmpty()
        rest.singleOrNull()?.let { condition ->
            ownConditions.firstOrNull { (own, matches) -> own.rule.app == app.takeIf { forApp } && condition in matches }
                ?.let { return it.first }
        }
        return subscriptionConditions.firstOrNull { it.second == conditions }?.let { MatchedRule.Subscription(it.first) }
    }

    companion object {
        val EMPTY = RuleIndex(emptyList(), emptyList(), Catalog())

        private fun conditionsOf(condition: RuleCondition, catalog: Catalog): Set<CoreCondition> =
            RuleSource.of(condition, catalog).flatMap { source ->
                when (source) {
                    is RuleSource.Listed -> RulePart.Listed(source.url, source.kind?.let(::setOf) ?: RuleSetKind.entries.toSet())
                    is RuleSource.Geo -> RulePart.Geo(source.type, source.code)
                    is RuleSource.Plain -> RulePart.Plain(source.match, source.value)
                }.conditions
            }.mapTo(HashSet()) { CoreCondition.of(it.substringBefore(CONDITION_SEPARATOR), it.substringAfter(CONDITION_SEPARATOR)) }

        private const val CONDITION_SEPARATOR = ','
    }
}

private data class CoreCondition(val type: String, val value: String) {
    val isProcess: Boolean get() = type in PROCESS_TYPES

    companion object {
        private val PROCESS_TYPES = setOf("PROCESSNAME", "PROCESSPATH")
        private const val IP_CIDR = "IPCIDR"
        private val LOGIC_TYPES = setOf("AND", "OR", "NOT")
        private val NESTED = Regex("""\(([A-Za-z-]+),([^()]*)\)""")

        fun of(type: String, value: String): CoreCondition {
            val key = type.replace("-", "").uppercase()
            val text = value.trim().lowercase()
            return CoreCondition(key, if (key == IP_CIDR) RuleValues.Cidr.normalize(text) ?: text else text)
        }

        fun parse(type: String, payload: String): List<CoreCondition> =
            if (of(type, "").type in LOGIC_TYPES) NESTED.findAll(payload).map { of(it.groupValues[1], it.groupValues[2]) }.toList()
            else listOf(of(type, payload))

        fun parse(condition: String): List<CoreCondition> =
            parse(condition.substringBefore(SubscriptionRule.TOKEN_SEPARATOR), condition.substringAfter(SubscriptionRule.TOKEN_SEPARATOR, ""))
    }
}
