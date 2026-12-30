package io.github.yulbax.erkin.data.rules

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget

@Entity(
    tableName = "routing_rules",
    indices = [Index("profileId"), Index("serverId")],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ServerEntity::class, parentColumns = ["id"], childColumns = ["serverId"], onDelete = ForeignKey.SET_NULL)
    ]
)
data class RoutingRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val target: String,
    val position: Int,
    val serverId: Long? = null,
    val app: String? = null
)

@Entity(
    tableName = "rule_conditions",
    indices = [Index("ruleId", "type", "value", unique = true)],
    foreignKeys = [ForeignKey(entity = RoutingRuleEntity::class, parentColumns = ["id"], childColumns = ["ruleId"], onDelete = ForeignKey.CASCADE)]
)
data class RuleConditionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ruleId: Long,
    val type: String,
    val value: String
) {
    fun toCondition(): RuleCondition? = RuleMatch.fromWire(type)?.let { RuleCondition(it, value) }
}

data class SavedRule(val id: Long, val rule: RoutingRule)

data class StoredRule(
    @Embedded val row: RoutingRuleEntity,
    @Relation(parentColumn = "id", entityColumn = "ruleId") val conditions: List<RuleConditionEntity>
) {
    fun toSaved(): SavedRule? {
        val target = RuleTarget.fromWire(row.target) ?: return null
        val known = conditions.sortedBy { it.id }.mapNotNull { it.toCondition() }.ifEmpty { return null }
        return SavedRule(row.id, RoutingRule(known, target, row.serverId.takeIf { target == RuleTarget.VPN }, row.app))
    }
}
