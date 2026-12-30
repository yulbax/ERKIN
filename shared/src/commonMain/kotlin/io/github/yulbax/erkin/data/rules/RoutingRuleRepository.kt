package io.github.yulbax.erkin.data.rules

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoutingRuleRepository(private val database: AppDatabase) {
    private val dao = database.routingRuleDao()

    val byRuleSet: Flow<Map<String, List<SavedRule>>> = using(RuleMatch.RULE_SET)

    val byCatalogSet: Flow<Map<String, List<SavedRule>>> = using(RuleMatch.CATALOG)

    suspend fun add(profile: ProfileId, rule: RoutingRule): Boolean {
        val added = rule.normalized() ?: return false
        database.transaction { dao.append(profile.value, added.copy(serverId = knownServer(rule.target, rule.serverId))) }
        return true
    }

    suspend fun update(id: Long, rule: RoutingRule): Boolean {
        val conditions = rule.normalized()?.conditions ?: return false
        database.transaction {
            dao.setRoute(id, rule.target.wire, knownServer(rule.target, rule.serverId))
            dao.setApp(id, rule.app)
            dao.replaceConditions(id, conditions)
        }
        return true
    }

    suspend fun setRoute(id: Long, target: RuleTarget, serverId: Long?) {
        database.transaction { dao.setRoute(id, target.wire, knownServer(target, serverId)) }
    }

    suspend fun delete(ids: List<Long>) = dao.delete(ids)

    suspend fun dropCondition(condition: RuleCondition) = dao.dropCondition(condition)

    suspend fun reorder(ids: List<Long>) = dao.reorder(ids)

    private fun using(match: RuleMatch): Flow<Map<String, List<SavedRule>>> = dao.observeOfType(match.wire).map { stored ->
        stored.mapNotNull { it.toSaved() }
            .flatMap { saved -> saved.rule.conditions.filter { it.match == match }.map { it.value to saved } }
            .groupBy({ it.first }, { it.second })
    }

    private suspend fun knownServer(target: RuleTarget, serverId: Long?): Long? =
        serverId?.takeIf { target == RuleTarget.VPN }?.let { database.serverDao().existing(listOf(it)).firstOrNull() }
}
