package io.github.yulbax.erkin.data.rules

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import kotlinx.coroutines.flow.Flow

@Dao
interface RoutingRuleDao {

    @Transaction
    @Query("SELECT * FROM routing_rules WHERE id IN (SELECT ruleId FROM rule_conditions WHERE type = :type) ORDER BY profileId, position, id")
    fun observeOfType(type: String): Flow<List<StoredRule>>

    @Insert
    suspend fun insertRow(rule: RoutingRuleEntity): Long

    @Insert
    suspend fun insertConditions(conditions: List<RuleConditionEntity>)

    @Query("UPDATE routing_rules SET target = :target, serverId = :serverId WHERE id = :id")
    suspend fun setRoute(id: Long, target: String, serverId: Long?)

    @Query("UPDATE routing_rules SET app = :app WHERE id = :id")
    suspend fun setApp(id: Long, app: String?)

    @Query("DELETE FROM routing_rules WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM rule_conditions WHERE ruleId = :ruleId")
    suspend fun clearConditions(ruleId: Long)

    @Query("DELETE FROM rule_conditions WHERE type = :type AND value = :value")
    suspend fun deleteCondition(type: String, value: String)

    @Query("SELECT ruleId FROM rule_conditions WHERE type = :type AND value = :value")
    suspend fun rulesWith(type: String, value: String): List<Long>

    @Query("DELETE FROM routing_rules WHERE id IN (:ids) AND id NOT IN (SELECT ruleId FROM rule_conditions)")
    suspend fun deleteEmpty(ids: List<Long>)

    @Query("UPDATE routing_rules SET app = :to WHERE profileId = :profileId AND app IN (:from)")
    suspend fun moveApp(profileId: Long, from: List<String>, to: String)

    @Query("SELECT COALESCE(MAX(position), 0) FROM routing_rules WHERE profileId = :profileId")
    suspend fun lastPosition(profileId: Long): Int

    @Transaction
    suspend fun insert(profileId: Long, position: Int, rule: RoutingRule): Long {
        val id = insertRow(RoutingRuleEntity(profileId = profileId, target = rule.target.wire, position = position, serverId = rule.serverId, app = rule.app))
        insertConditions(id, rule.conditions)
        return id
    }

    @Transaction
    suspend fun append(profileId: Long, rule: RoutingRule): Long = insert(profileId, lastPosition(profileId) + 1, rule)

    @Transaction
    suspend fun insertAll(profileId: Long, rules: List<RoutingRule>) {
        rules.forEachIndexed { index, rule -> insert(profileId, index + 1, rule) }
    }

    @Transaction
    suspend fun replaceConditions(id: Long, conditions: List<RuleCondition>) {
        clearConditions(id)
        insertConditions(id, conditions)
    }

    private suspend fun insertConditions(ruleId: Long, conditions: List<RuleCondition>) =
        insertConditions(conditions.map { RuleConditionEntity(ruleId = ruleId, type = it.match.wire, value = it.value) })

    @Transaction
    suspend fun dropCondition(condition: RuleCondition) {
        val using = rulesWith(condition.match.wire, condition.value)
        deleteCondition(condition.match.wire, condition.value)
        deleteEmpty(using)
    }

    @Query("UPDATE routing_rules SET position = :position WHERE id = :id")
    suspend fun updatePosition(id: Long, position: Int)

    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> updatePosition(id, index + 1) }
    }
}
