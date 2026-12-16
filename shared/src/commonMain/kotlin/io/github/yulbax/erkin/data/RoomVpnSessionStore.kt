package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.vpn.SessionInputs
import io.github.yulbax.erkin.vpn.VpnSessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

class RoomVpnSessionStore(
    private val database: AppDatabase,
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository,
    private val servers: ServerRepository,
    private val dueSubscriptions: DueSubscriptionRefresher,
    private val catalog: CatalogStore
) : VpnSessionStore {

    override fun inputs(): Flow<SessionInputs> =
        combine(profiles.active, servers.servers, servers.groups, settings.settings, catalog.catalog, ::inputsOf).distinctUntilChanged()

    override suspend fun load(): SessionInputs = database.transaction {
        inputsOf(
            profiles.active(),
            database.serverDao().getAll(),
            database.serverGroupDao().getAll(),
            database.settingsDao().getSettings() ?: SettingsEntity(),
            catalog.catalog.value
        )
    }

    private fun inputsOf(profile: Profile, servers: List<ServerEntity>, groups: List<ServerGroupEntity>, settings: SettingsEntity, catalog: Catalog) =
        SessionInputs(profile, servers, groups, settings.balancerMode(), settings.missesBeforeSwitch(), catalog)

    override suspend fun refreshServers() = servers.refreshDescriptors()

    override suspend fun refreshSubscription(groupId: Long): ServerOperationResult = servers.refreshSubscription(groupId)

    override suspend fun refreshDueSubscriptions() = dueSubscriptions.refreshDue()

    override suspend fun select(profile: ProfileId, server: ServerEntity) = servers.select(profile, server)
}
