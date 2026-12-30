package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.byedpi.SiteListBackup
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.serialization.Serializable

@Serializable
data class AppConfigBackup(
    val version: Int,
    val profiles: List<ProfileBackup>? = null,
    val servers: List<ServerBackup>? = null,
    val settings: SettingsEntity? = null,
    val siteLists: List<SiteListBackup>? = null,
    val hwid: String? = null
) {
    companion object {
        const val CURRENT_VERSION = 12
        const val MAX_IMPORT_BYTES = 5L * 1024 * 1024
        const val MAX_ENTRIES_PER_SECTION = 10_000
        const val MAX_PROFILES = 100
    }
}

@Serializable
data class ProfileBackup(
    val uid: String,
    val name: String = "",
    val active: Boolean = false,
    val mainServer: Long? = null,
    val mainGroup: Long? = null,
    val settings: ProfileSettings = ProfileSettings(),
    val apps: Map<String, String> = emptyMap(),
    val appServers: Map<String, Long> = emptyMap(),
    val explicitApps: Boolean = false,
    val rules: List<RuleBackup> = emptyList()
)

@Serializable
data class RuleBackup(
    val conditions: List<ConditionBackup> = emptyList(),
    val target: String = "",
    val serverId: Long? = null,
    val app: String? = null
) {
    fun toRule(): RoutingRule? {
        val target = RuleTarget.fromWire(target) ?: return null
        val known = conditions.map { it.toCondition() ?: return null }
        return RoutingRule(known, target, serverId.takeIf { target == RuleTarget.VPN }, app).takeIf { it.normalized() == it }
    }

    companion object {
        fun of(rule: RoutingRule) = RuleBackup(rule.conditions.map { ConditionBackup(it.match.wire, it.value) }, rule.target.wire, rule.serverId, rule.app)
    }
}

@Serializable
data class ConditionBackup(val type: String = "", val value: String = "") {
    fun toCondition(): RuleCondition? = RuleMatch.fromWire(type)?.let { RuleCondition(it, value) }
}
