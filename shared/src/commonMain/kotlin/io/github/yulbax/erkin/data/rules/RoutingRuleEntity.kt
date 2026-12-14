package io.github.yulbax.erkin.data.rules

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
@Entity(
    tableName = "routing_rules",
    indices = [Index("profileId"), Index("serverId")],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ServerEntity::class, parentColumns = ["id"], childColumns = ["serverId"], onDelete = ForeignKey.SET_NULL)
    ]
)
data class RoutingRuleEntity(
    @Transient @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @Transient val profileId: Long = 0,
    val type: String = "",
    val value: String = "",
    val target: String = "",
    @Transient val position: Int = 0,
    val serverId: Long? = null,
    val app: String? = null
) {
    fun toRule(): RoutingRule? {
        val match = RuleMatch.fromWire(type) ?: return null
        val target = RuleTarget.fromWire(target) ?: return null
        return RoutingRule(match, value, target, serverId.takeIf { target == RuleTarget.VPN }, app)
    }

    fun upgraded(): RoutingRuleEntity = when (type) {
        LEGACY_COUNTRY -> copy(type = RuleMatch.RULE_SET.wire, value = RuleLists.country(value).url)
        LEGACY_LIST -> copy(type = RuleMatch.RULE_SET.wire)
        else -> this
    }

    companion object {
        const val LEGACY_COUNTRY = "country"
        const val LEGACY_LIST = "list"
    }
}
