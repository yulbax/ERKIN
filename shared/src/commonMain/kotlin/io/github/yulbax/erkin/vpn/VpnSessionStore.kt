package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.server.AppliedSubscriptionRules
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.data.server.resolve
import io.github.yulbax.erkin.vpn.core.BalancerMode
import kotlinx.coroutines.flow.Flow

data class SessionInputs(
    val profile: Profile,
    val servers: List<ServerEntity>,
    val groups: List<ServerGroupEntity> = emptyList(),
    val balancerMode: BalancerMode = BalancerMode.DEFAULT,
    val missesToSwitch: Int = ServerProbePolicy.MISSES_TO_SWITCH,
    val catalog: Catalog = Catalog()
) {
    val main: MainServer = profile.main.resolve(servers, groups.associateBy { it.id })

    val mainGroup: ServerGroupEntity? get() = main.server?.groupId?.let { id -> groups.firstOrNull { it.id == id } }

    val subscriptionRules: AppliedSubscriptionRules? get() = mainGroup?.appliedRules
}

interface VpnSessionStore {
    fun inputs(): Flow<SessionInputs>

    suspend fun load(): SessionInputs

    suspend fun refreshServers()

    suspend fun refreshSubscription(groupId: Long): ServerOperationResult

    suspend fun refreshDueSubscriptions()

    suspend fun select(profile: ProfileId, server: ServerEntity)
}
