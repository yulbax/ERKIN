package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleTarget

data class RuleForm(
    val conditions: List<RuleCondition> = emptyList(),
    val target: RuleTarget? = RuleTarget.DIRECT,
    val serverId: Long? = null,
    val app: String? = null,
    private val suggestsTarget: Boolean = true
) {
    val rule: RoutingRule? get() = target?.takeIf { conditions.isNotEmpty() }?.let { RoutingRule(conditions, it, serverId, app) }

    fun withConditions(changed: List<RuleCondition>, catalog: Catalog): RuleForm {
        val form = copy(conditions = changed.distinct())
        if (!suggestsTarget) return form
        val suggested = changed.mapNotNullTo(HashSet()) { catalog.preset(it.match, it.value)?.target }
        return form.routedTo(if (suggested.isEmpty()) target ?: RuleTarget.DIRECT else suggested.singleOrNull())
    }

    fun withTarget(chosen: RuleTarget): RuleForm = routedTo(chosen).copy(suggestsTarget = false)

    private fun routedTo(target: RuleTarget?): RuleForm = copy(target = target, serverId = serverId.takeIf { target == RuleTarget.VPN })

    companion object {
        fun of(rule: RoutingRule, isNew: Boolean): RuleForm = RuleForm(rule.conditions, rule.target, rule.serverId, rule.app, suggestsTarget = isNew)
    }
}

fun List<RuleCondition>.replacing(old: RuleCondition?, new: List<RuleCondition>): List<RuleCondition> =
    (if (old == null) this + new else flatMap { if (it == old) new else listOf(it) }).distinct()

fun List<RuleCondition>.toggling(condition: RuleCondition): List<RuleCondition> =
    if (condition in this) this - condition else this + condition

fun RuleCondition.listState(states: Map<String, RuleListState>): RuleListState? = RuleLists.url(this)?.let { states[it] ?: RuleListState() }

fun RuleCondition.isBroken(states: Map<String, RuleListState>, catalog: Catalog): Boolean =
    listState(states)?.failed == true || catalog.lacks(match, value)

fun ruleTitle(names: List<String>): String = if (names.size > 1) "${names.first()} +${names.size - 1}" else names.single()

class ConditionText(val name: String, val description: String, val broken: Boolean)

data class RuleSummary(val title: String, val subtitle: String, val broken: Boolean) {
    companion object {
        fun of(conditions: List<ConditionText>): RuleSummary {
            val broken = conditions.firstOrNull { it.broken }
            val subtitle = when {
                conditions.size == 1 -> conditions.single().description
                broken != null -> "${broken.name}: ${broken.description}"
                else -> conditions.drop(1).joinToString(" · ") { it.name }
            }
            return RuleSummary(ruleTitle(conditions.map { it.name }), subtitle, broken != null)
        }
    }
}
