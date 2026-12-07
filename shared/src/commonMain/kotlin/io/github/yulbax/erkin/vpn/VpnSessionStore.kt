package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.profile.AppliedSubscriptionRules
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileOperationResult
import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import io.github.yulbax.erkin.vpn.core.RoutingRule
import kotlinx.coroutines.flow.Flow

data class SessionInputs(
    val selected: ProfileEntity?,
    val profiles: List<ProfileEntity>,
    val settings: SettingsEntity,
    val apps: List<App>,
    val rules: List<RoutingRule> = emptyList(),
    val newAppsChannel: ConnectionType = ConnectionType.BYPASS,
    val subscriptionRules: AppliedSubscriptionRules? = null,
    val wholeGroup: WholeGroup? = null
)

data class WholeGroup(val id: Long, val name: String)

interface VpnSessionStore {
    suspend fun refreshProfiles()

    suspend fun load(): SessionInputs

    fun routingChanges(): Flow<Unit>

    fun byeDpiArgsChanges(): Flow<String>

    suspend fun selectedGroup(): ServerGroupEntity?

    suspend fun refreshSubscription(groupId: Long): ProfileOperationResult

    suspend fun refreshDueSubscriptions()

    suspend fun select(profile: ProfileEntity)
}
