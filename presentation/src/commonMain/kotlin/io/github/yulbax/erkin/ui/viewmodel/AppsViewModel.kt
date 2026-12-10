package io.github.yulbax.erkin.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.AppDao
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.hasOwnChannel
import io.github.yulbax.erkin.ui.platform.supportsSystemAppsFilter
import io.github.yulbax.erkin.ui.platform.platformNewAppsConnectionType
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.VpnStateRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class AppInfo(
    val packageName: String,
    val name: String,
    val isSystemApp: Boolean,
    val isLaunchable: Boolean = true,
    val connectionType: ConnectionType = ConnectionType.VPN,
    val path: String? = null,
    val serverId: Long? = null,
    val inheritedFrom: String? = null,
    val listedUnderSystem: Boolean = false
)

class AppsViewModel(
    private val appDao: AppDao,
    private val installedAppsRepository: InstalledAppsSource,
    private val settingsRepository: SettingsRepository,
    vpnStateRepository: VpnStateRepository,
    probeResults: ProbeResults,
    stored: StoredDataCache
) : ViewModel() {

    val serverChoices: StateFlow<ServerChoices> = serverChoicesOf(stored, vpnStateRepository, probeResults)

    val appsHintSeen: StateFlow<Boolean> = stored.settings
        .map { it.appsHintSeen }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), stored.current.value?.settings?.appsHintSeen ?: true)

    fun dismissAppsHint() {
        viewModelScope.launch {
            settingsRepository.update { it.copy(appsHintSeen = true) }
        }
    }

    val isLoading: StateFlow<Boolean> = installedAppsRepository.isLoading
    val error: StateFlow<String?> = installedAppsRepository.error

    val apps: StateFlow<List<AppInfo>> = appInfosOf(installedAppsRepository, appDao, settingsRepository)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    var query by mutableStateOf("")
        private set

    private val _scope = MutableStateFlow(AppScope.ALL)
    val scope: StateFlow<AppScope> = _scope

    private val _filter = MutableStateFlow<AppFilter?>(null)
    val filter: StateFlow<AppFilter?> = _filter

    private val _mode = MutableStateFlow<AppsMode>(AppsMode.Browsing)
    val mode: StateFlow<AppsMode> = _mode

    val visibleApps: StateFlow<List<AppInfo>> = combine(
        apps,
        snapshotFlow { query },
        scope,
        filter,
        ::filterApps
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val pathPrograms: StateFlow<List<AppInfo>> = combine(
        snapshotFlow { query }.debounce(PROGRAM_SEARCH_DELAY).mapLatest { installedAppsRepository.programsMatching(it) },
        apps,
        appDao.getAllApps(),
        settingsRepository.settings
    ) { matches, listed, saved, current ->
        val shown = listed.mapTo(HashSet()) { it.packageName }
        appInfos(matches.filterNot { it.packageName in shown }, saved, current.newAppsConnectionType(platformNewAppsConnectionType))
    }.combine(scope) { programs, within -> programs.filter { it in within } }
        .combine(filter) { programs, chosen -> programs.filter { chosen?.matches(it) ?: true } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    fun updateQuery(value: String) {
        query = value
    }

    fun selectFilter(filter: AppFilter?) {
        _filter.value = filter
    }

    fun selectScope(scope: AppScope) {
        _scope.value = scope
        _filter.value = null
    }

    fun startSelecting(packageName: String? = null) {
        _mode.value = AppsMode.Selecting(setOfNotNull(packageName))
    }

    fun toggleSelected(packageName: String) {
        _mode.update { mode -> (mode as? AppsMode.Selecting)?.toggled(packageName) ?: mode }
    }

    fun selectAllVisible() {
        _mode.value = AppsMode.Selecting(visibleApps.value.mapTo(HashSet()) { it.packageName })
    }

    fun stopSelecting() {
        _mode.value = AppsMode.Browsing
    }

    fun setConnectionType(app: AppInfo, type: ConnectionType) {
        viewModelScope.launch {
            appDao.setConnectionTypes(listOf(app.stored(type)))
        }
    }

    fun setServer(app: AppInfo, serverId: Long?) {
        viewModelScope.launch {
            appDao.setConnectionTypes(listOf(app.stored(ConnectionType.VPN, serverId)))
        }
    }

    fun setConnectionTypeForSelection(type: ConnectionType): List<AppInfo> =
        changeSelection { it.stored(type) }

    fun setServerForSelection(serverId: Long?): List<AppInfo> =
        changeSelection { it.stored(ConnectionType.VPN, serverId) }

    fun restoreConnectionTypes(snapshot: List<AppInfo>) {
        if (snapshot.isEmpty()) return
        viewModelScope.launch {
            appDao.setConnectionTypes(snapshot.map { it.stored(it.connectionType) })
        }
    }

    private fun changeSelection(change: (AppInfo) -> App): List<AppInfo> {
        val packages = (_mode.value as? AppsMode.Selecting)?.packages.orEmpty()
        val snapshot = (apps.value + pathPrograms.value).filter { it.packageName in packages }
        stopSelecting()
        viewModelScope.launch {
            appDao.setConnectionTypes(snapshot.map(change))
        }
        return snapshot
    }

    private fun AppInfo.stored(
        type: ConnectionType,
        server: Long? = serverId.takeIf { type == ConnectionType.VPN }
    ) = App(packageName, name, isSystemApp, type, serverId = server)

    fun retry() {
        installedAppsRepository.retry()
    }

    fun refresh() {
        installedAppsRepository.refresh()
    }
}

private val PROGRAM_SEARCH_DELAY = 250.milliseconds

internal fun appInfosOf(
    installed: InstalledAppsSource,
    appDao: AppDao,
    settings: SettingsRepository
): Flow<List<AppInfo>> = combine(installed.installedApps, appDao.getAllApps(), settings.settings) { apps, saved, current ->
    appInfos(apps, saved, current.newAppsConnectionType(platformNewAppsConnectionType), systemApart = supportsSystemAppsFilter)
}

internal class AppLookup(apps: List<AppInfo>) {
    private val byId = apps.associateBy { it.packageName }
    private val byPath = apps.associateBy { (it.path ?: it.packageName).lowercase() }

    fun find(id: String, path: String?): AppInfo? = byId[id] ?: path?.ifEmpty { null }?.let { byPath[it.lowercase()] }
}

internal fun appInfos(installed: List<InstalledApp>, saved: List<App>, newApps: ConnectionType, systemApart: Boolean = false): List<AppInfo> {
    val byId = saved.associateBy { it.packageName }
    val byPath = saved.associateBy { (it.path ?: it.packageName).lowercase() }
    fun channelOf(record: App?): App? = record?.takeIf { it.hasOwnChannel(newApps) }
    return installed.map { app ->
        val own = channelOf(byId[app.packageName])
        when (val owner = app.owner?.takeIf { own == null }) {
            null -> app.toAppInfo(own?.connectionType ?: newApps, own?.serverId, systemApart = systemApart)
            else -> {
                val record = byId[owner] ?: byPath[owner.lowercase()]
                val channel = channelOf(record)
                app.toAppInfo(channel?.connectionType ?: newApps, channel?.serverId, systemApart, inheritedFrom = record?.name ?: owner.substringAfterLast('/'))
            }
        }
    }
}

private fun InstalledApp.toAppInfo(
    connectionType: ConnectionType,
    serverId: Long?,
    systemApart: Boolean,
    inheritedFrom: String? = null
) = AppInfo(
    packageName = packageName,
    name = name,
    isSystemApp = isSystemApp,
    isLaunchable = isLaunchable,
    connectionType = connectionType,
    path = path,
    serverId = serverId,
    inheritedFrom = inheritedFrom,
    listedUnderSystem = systemApart && !isRegular
)
