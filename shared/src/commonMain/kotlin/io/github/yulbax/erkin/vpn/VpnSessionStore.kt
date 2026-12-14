package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.server.AppliedSubscriptionRules
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.vpn.core.RoutingRule
import kotlinx.coroutines.flow.Flow

data class SessionInputs(
    val selected: ServerEntity?,
    val servers: List<ServerEntity>,
    val settings: SettingsEntity,
    val apps: List<App>,
    val rules: List<RoutingRule> = emptyList(),
    val newAppsChannel: ConnectionType = ConnectionType.BYPASS,
    val subscriptionRules: AppliedSubscriptionRules? = null,
    val wholeGroup: WholeGroup? = null
)

data class WholeGroup(val id: Long, val name: String)

interface VpnSessionStore {
    suspend fun refreshServers()

    suspend fun load(): SessionInputs

    fun routingChanges(): Flow<Unit>

    fun byeDpiArgsChanges(): Flow<String>

    suspend fun selectedGroup(): ServerGroupEntity?

    suspend fun refreshSubscription(groupId: Long): ServerOperationResult

    suspend fun refreshDueSubscriptions()

    suspend fun select(server: ServerEntity)
}
