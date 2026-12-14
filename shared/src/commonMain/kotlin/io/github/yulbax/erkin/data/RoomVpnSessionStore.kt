package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.runsWhole
import io.github.yulbax.erkin.vpn.SessionInputs
import io.github.yulbax.erkin.vpn.VpnSessionStore
import io.github.yulbax.erkin.vpn.WholeGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomVpnSessionStore(
    private val database: AppDatabase,
    private val serverRepository: ServerRepository,
    private val dueSubscriptions: DueSubscriptionRefresher,
    private val platformNewAppsChannel: ConnectionType
) : VpnSessionStore {

    override suspend fun refreshServers() = serverRepository.refreshDescriptors()

    override suspend fun load(): SessionInputs {
        val serverDao = database.serverDao()
        val settings = database.settingsDao().getSettings() ?: SettingsEntity()
        val selected = serverDao.getSelected()
        val servers = serverDao.getAll()
        val group = selected?.groupId?.let { database.serverGroupDao().get(it) }
        return SessionInputs(
            selected = selected,
            servers = servers,
            settings = settings,
            apps = database.appDao().getAllAppsSnapshot(),
            rules = database.routingRuleDao().getAll().mapNotNull { it.toRule() },
            newAppsChannel = settings.newAppsConnectionType(platformNewAppsChannel),
            subscriptionRules = group?.appliedRules,
            wholeGroup = group?.takeIf { it.runsWhole(servers) }?.let { WholeGroup(it.id, it.displayName) }
        )
    }

    override fun routingChanges(): Flow<Unit> =
        combine(
            combine(
                database.serverDao().observeAll(),
                database.serverDao().observeSelected(),
                database.appDao().getAllApps(),
                database.routingRuleDao().observeAll(),
                database.settingsDao().observeSettings().map { listOf(it?.newAppsConnectionType, it?.balancerMode) }
            ) { servers, selected, apps, rules, newApps -> listOf(servers, selected, apps, rules, newApps) },
            database.serverGroupDao().observeAll().map { groups -> groups.map { listOf(it.id, it.rulesEnabled, it.rules, it.wholeGroup) } }
        ) { routing, subscriptionRules -> listOf(routing, subscriptionRules) }
            .distinctUntilChanged()
            .map { }

    override fun byeDpiArgsChanges(): Flow<String> =
        database.settingsDao().observeSettings()
            .map { it?.byeDpiArgs.orEmpty() }
            .distinctUntilChanged()

    override suspend fun selectedGroup(): ServerGroupEntity? =
        database.serverDao().getSelected()?.groupId?.let { database.serverGroupDao().get(it) }

    override suspend fun refreshSubscription(groupId: Long): ServerOperationResult =
        serverRepository.refreshSubscription(groupId)

    override suspend fun refreshDueSubscriptions() = dueSubscriptions.refreshDue()

    override suspend fun select(server: ServerEntity) = serverRepository.select(server)
}
