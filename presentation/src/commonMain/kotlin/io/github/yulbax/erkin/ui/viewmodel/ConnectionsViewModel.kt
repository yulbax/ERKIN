package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.CatalogStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.ProxyRef
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.connections.AppActivity
import io.github.yulbax.erkin.vpn.connections.ConnectionMonitor
import io.github.yulbax.erkin.vpn.connections.ConnectionRoute
import io.github.yulbax.erkin.vpn.connections.RuleIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class ConnectionApp(
    val id: String,
    val ruleApp: String,
    val name: String?,
    val path: String?,
    val channel: ConnectionType?,
    val serverId: Long?,
    val activity: AppActivity,
    val location: String? = null
) {
    val isService: Boolean get() = activity.isService

    val ruleReach: RuleReach get() = when {
        isService -> RuleReach.NONE
        ruleApp.isBlank() -> RuleReach.ALL_APPS
        else -> RuleReach.THIS_APP
    }

    val knownName: String? get() = if (isService) SERVICE_NAME else name ?: executableName(id).ifEmpty { null }

    fun route(choices: ServerChoices): ConnectionRoute? = channel?.let { own ->
        val bound = choices.current(own, serverId) as? CurrentServer.Bound
        ConnectionRoute(own, bound?.let { ProxyRef.Server(it.serverId) })
    }

    companion object {
        const val SERVICE_NAME = "ERKIN"
        val TRAFFIC_CHANNELS = listOf(ConnectionType.DIRECT, ConnectionType.BYEDPI, ConnectionType.VPN, ConnectionType.BLOCK)
    }
}

internal fun List<ConnectionApp>.withNamesakesLocated(): List<ConnectionApp> {
    val namesakes = filter { it.knownName != null }.groupBy { it.knownName }.values.filter { it.size > 1 }.flatten().mapTo(HashSet()) { it.id }
    return map { app -> if (app.id in namesakes) app.copy(location = app.path) else app }
}

fun List<ConnectionApp>.totalTraffic(): Map<ConnectionType, Long> = fold(emptyMap()) { total, app ->
    val part = app.activity.traffic
    (total.keys + part.keys).associateWith { (total[it] ?: 0) + (part[it] ?: 0) }
}

class ConnectionsViewModel(
    monitor: ConnectionMonitor,
    installedApps: InstalledAppsSource,
    profiles: ProfileRepository,
    serverRepository: ServerRepository,
    vpnStateRepository: VpnStateRepository,
    private val rules: RoutingRuleRepository,
    probeResults: ProbeResults,
    stored: StoredDataCache,
    catalog: CatalogStore
) : ViewModel() {

    val running: StateFlow<Boolean> = vpnStateRepository.state.map { it.isActive }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), false)

    val apps: StateFlow<List<ConnectionApp>> = combine(
        monitor.activity,
        appInfosOf(installedApps, profiles)
    ) { activity, apps ->
        val lookup = AppLookup(apps)
        activity.map { app -> app.resolve(lookup.find(app.app, app.path)) }.withNamesakesLocated()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    val serverChoices: StateFlow<ServerChoices> = serverChoicesOf(stored, vpnStateRepository, probeResults)

    val ruleIndex: StateFlow<RuleIndex> = combine(stored.profile, serverRepository.groups, catalog.catalog) { profile, groups, current ->
        RuleIndex(profile.rules.mapNotNull { it.toRule() }, groups.mapNotNull { it.appliedRules }, current)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), RuleIndex.EMPTY)

    val rulesByApp: StateFlow<Map<String, List<RoutingRuleEntity>>> = stored.profile
        .map { profile -> profile.rules.mapNotNull { rule -> rule.app?.let { it to rule } }.groupBy({ it.first }, { it.second }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    fun deleteRule(rule: RoutingRuleEntity) {
        viewModelScope.launch(Dispatchers.IO) { rules.delete(listOf(rule)) }
    }

    private fun AppActivity.resolve(known: AppInfo?) = ConnectionApp(
        id = app,
        ruleApp = known?.packageName ?: app,
        name = known?.name,
        path = if (known != null) known.path else path.ifEmpty { null },
        channel = known?.connectionType,
        serverId = known?.serverId,
        activity = this
    )
}
