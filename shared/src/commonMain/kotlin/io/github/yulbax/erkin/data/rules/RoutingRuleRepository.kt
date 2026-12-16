package io.github.yulbax.erkin.data.rules

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoutingRuleRepository(private val database: AppDatabase) {
    private val dao = database.routingRuleDao()

    val byRuleSet: Flow<Map<String, List<RoutingRuleEntity>>> =
        dao.observeOfType(RuleMatch.RULE_SET.wire).map { rules -> rules.groupBy { it.value } }

    val byCatalogSet: Flow<Map<String, List<RoutingRuleEntity>>> =
        dao.observeOfType(RuleMatch.CATALOG.wire).map { rules -> rules.groupBy { it.value } }

    suspend fun add(profile: ProfileId, match: RuleMatch, raw: String, target: RuleTarget, serverId: Long? = null, app: String? = null): Boolean {
        val value = match.normalize(raw) ?: return false
        database.transaction {
            dao.append(profile.value, retargeted(RoutingRuleEntity(type = match.wire, value = value, app = app), target, serverId))
        }
        return true
    }

    suspend fun update(rule: RoutingRuleEntity, match: RuleMatch, raw: String, target: RuleTarget, serverId: Long?, app: String?): Boolean {
        val value = match.normalize(raw) ?: return false
        database.transaction { dao.update(retargeted(rule, target, serverId).copy(type = match.wire, value = value, app = app)) }
        return true
    }

    suspend fun setTarget(rule: RoutingRuleEntity, target: RuleTarget) {
        database.transaction { dao.update(retargeted(rule, target, rule.serverId)) }
    }

    suspend fun setServer(rule: RoutingRuleEntity, serverId: Long?) {
        database.transaction { dao.update(retargeted(rule, RuleTarget.VPN, serverId)) }
    }

    private suspend fun retargeted(rule: RoutingRuleEntity, target: RuleTarget, serverId: Long?): RoutingRuleEntity {
        val known = serverId?.takeIf { target == RuleTarget.VPN }?.let { database.serverDao().existing(listOf(it)).firstOrNull() }
        return rule.copy(target = target.wire, serverId = known)
    }

    suspend fun delete(rules: List<RoutingRuleEntity>) {
        dao.deleteMany(rules)
    }

    suspend fun reorder(ids: List<Long>) {
        dao.reorder(ids)
    }
}
