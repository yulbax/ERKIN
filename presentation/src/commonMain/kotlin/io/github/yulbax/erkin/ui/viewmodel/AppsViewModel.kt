package io.github.yulbax.erkin.ui.viewmodel

import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.isExecutablePath
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.withChannels
import io.github.yulbax.erkin.ui.platform.supportsSystemAppsFilter
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.VpnStateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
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
    val listedUnderSystem: Boolean = false,
    val inherits: Boolean = false,
    val inheritsFromLauncher: Boolean = false
) {
    val channel: Channel get() = Channel(connectionType, serverId)
}

class ChannelsBefore(val profile: ProfileId, val apps: List<AppInfo>) {
    val size: Int get() = apps.size
}

class AppsViewModel(
    private val installedAppsRepository: InstalledAppsSource,
    private val settingsRepository: SettingsRepository,
    private val profiles: ProfileRepository,
    vpnStateRepository: VpnStateRepository,
    probeResults: ProbeResults,
    private val stored: StoredDataCache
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

    val apps: StateFlow<List<AppInfo>> = appInfosOf(installedAppsRepository, profiles)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    val scopes: List<AppScope> = AppScope.offered(supportsSystemAppsFilter, installedAppsRepository.listsEveryProgram)

    val everything: StateFlow<List<AppInfo>> = combine(
        flow { emit(installedAppsRepository.everyProgram()) },
        apps,
        profiles.knownApps,
        profiles.active
    ) { programs, listed, known, profile -> everyApp(listed, programs, known.withChannels(profile.channels), profile.newApps, profile.inherits) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    private val _scope = MutableStateFlow(scopes.firstOrNull() ?: AppScope.ALL)
    val scope: StateFlow<AppScope> = _scope

    private val _filter = MutableStateFlow<AppFilter?>(null)
    val filter: StateFlow<AppFilter?> = _filter

    private val _mode = MutableStateFlow<AppsMode>(AppsMode.Browsing)
    val mode: StateFlow<AppsMode> = _mode

    val appSearch = AppSearch(installedAppsRepository, apps.map { listed -> listed.map { it.packageName } }, viewModelScope)

    val visibleApps: StateFlow<List<AppInfo>> = combine(
        apps,
        everything,
        snapshotFlow { appSearch.query },
        scope,
        filter
    ) { listed, all, query, within, chosen -> filterApps(if (within == AppScope.EVERYTHING) all else listed, query, within, chosen) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    val pathPrograms: StateFlow<List<AppInfo>> = combine(
        appSearch.programs,
        profiles.knownApps,
        profiles.active
    ) { programs, known, profile ->
        appInfos(programs, known.withChannels(profile.channels), profile.newApps, inheritsChannels = profile.inherits)
    }.combine(scope) { programs, within -> if (within == AppScope.EVERYTHING) emptyList() else programs.filter { it in within } }
        .combine(filter) { programs, chosen -> programs.filter { chosen?.matches(it) ?: true } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    private val _revealing = MutableStateFlow<String?>(null)
    val revealing: StateFlow<String?> = _revealing

    fun reveal(packageName: String) {
        viewModelScope.launch {
            val scope = scopeListing(packageName)
            if (scope == null && !isExecutablePath(packageName)) return@launch
            stopSelecting()
            selectScope(scope ?: _scope.value)
            appSearch.search(if (scope == null) packageName else "")
            _revealing.value = packageName
        }
    }

    fun onRevealed() {
        _revealing.value = null
    }

    private suspend fun scopeListing(packageName: String): AppScope? {
        val listed = apps.first { it.isNotEmpty() }.firstOrNull { it.packageName == packageName }
        return when {
            listed != null -> scopes.firstOrNull { listed in it } ?: AppScope.ALL
            AppScope.EVERYTHING !in scopes -> null
            else -> AppScope.EVERYTHING.takeIf { everything.first { it.isNotEmpty() }.any { it.packageName == packageName } }
        }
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

    val inheritsChannels: Boolean get() = profiles.inheritsChannels

    fun inherit(app: AppInfo) {
        viewModelScope.launch {
            profiles.inherit(profiles.active().id, listOf(app.packageName))
        }
    }

    fun inheritForSelection(): ChannelsBefore? = changeSelection { profile, apps -> profiles.inherit(profile, apps.map { it.packageName }) }

    fun setConnectionType(app: AppInfo, type: ConnectionType) {
        viewModelScope.launch {
            profiles.setChannels(profiles.active().id, listOf(app.stored(type)))
        }
    }

    fun setServer(app: AppInfo, serverId: Long?) {
        viewModelScope.launch {
            profiles.setChannels(profiles.active().id, listOf(app.stored(ConnectionType.VPN, serverId)))
        }
    }

    fun setConnectionTypeForSelection(type: ConnectionType): ChannelsBefore? =
        changeSelection { profile, apps -> profiles.setChannels(profile, apps.map { it.stored(type) }) }

    fun setServerForSelection(serverId: Long?): ChannelsBefore? =
        changeSelection { profile, apps -> profiles.setChannels(profile, apps.map { it.stored(ConnectionType.VPN, serverId) }) }

    fun restoreConnectionTypes(before: ChannelsBefore) {
        val (inheriting, pinned) = before.apps.partition { it.inherits }
        viewModelScope.launch {
            profiles.setChannels(before.profile, pinned.map { it.stored(it.connectionType) })
            if (inheriting.isNotEmpty()) profiles.inherit(before.profile, inheriting.map { it.packageName })
        }
    }

    private fun changeSelection(change: suspend (ProfileId, List<AppInfo>) -> Unit): ChannelsBefore? {
        val profile = stored.current.value?.profile ?: return null
        val packages = (_mode.value as? AppsMode.Selecting)?.packages.orEmpty()
        val listed = if (scope.value == AppScope.EVERYTHING) everything.value else apps.value
        val selected = (listed + pathPrograms.value).filter { it.packageName in packages }
        stopSelecting()
        viewModelScope.launch {
            change(profile.id, selected)
        }
        return ChannelsBefore(profile.id, selected)
    }

    private fun AppInfo.stored(
        type: ConnectionType,
        server: Long? = serverId.takeIf { type == ConnectionType.VPN }
    ) = App(packageName, name, isSystemApp, type, path, server)

    fun retry() {
        installedAppsRepository.retry()
    }

    fun refresh() {
        installedAppsRepository.refresh()
    }
}

internal fun appInfosOf(
    installed: InstalledAppsSource,
    profiles: ProfileRepository
): Flow<List<AppInfo>> = combine(installed.installedApps, profiles.knownApps, profiles.active) { apps, known, profile ->
    appInfos(apps, known.withChannels(profile.channels), profile.newApps, supportsSystemAppsFilter, profile.inherits)
}

internal fun everyApp(listed: List<AppInfo>, programs: List<InstalledApp>, saved: List<App>, newApps: ConnectionType, inherits: Boolean): List<AppInfo> {
    val shown = listed.flatMap { listOfNotNull(it.packageName, it.path) }.mapTo(HashSet()) { it.lowercase() }
    val unlisted = programs.filterNot { program -> program.packageName.lowercase() in shown || program.path?.lowercase() in shown }
    val extra = appInfos(unlisted, saved, newApps, inheritsChannels = inherits)
        .map { it.copy(inheritsFromLauncher = it.inherits && it.inheritedFrom == null) }
    return (listed + extra).sortedBy { it.name.lowercase() }
}

internal class AppLookup(apps: List<AppInfo>) {
    private val byId = apps.associateBy { it.packageName }
    private val byPath = apps.associateBy { (it.path ?: it.packageName).lowercase() }

    fun find(id: String, path: String?): AppInfo? = byId[id] ?: path?.ifEmpty { null }?.let { byPath[it.lowercase()] }
}

internal fun appInfos(
    installed: List<InstalledApp>,
    saved: List<App>,
    newApps: ConnectionType,
    systemApart: Boolean = false,
    inheritsChannels: Boolean = false
): List<AppInfo> {
    val byId = saved.associateBy { it.packageName }
    val byPath = saved.associateBy { (it.path ?: it.packageName).lowercase() }
    fun channelOf(record: App?): App? = record?.takeIf { it.channel.isOwn(newApps, inheritsChannels) }
    return installed.map { app ->
        val own = channelOf(byId[app.packageName])
        when (val owner = app.owner?.takeIf { own == null }) {
            null -> app.toAppInfo(own?.connectionType ?: newApps, own?.serverId, systemApart = systemApart, inherits = inheritsChannels && own == null)
            else -> {
                val record = byId[owner] ?: byPath[owner.lowercase()]
                val channel = channelOf(record)
                app.toAppInfo(
                    channel?.connectionType ?: newApps,
                    channel?.serverId,
                    systemApart,
                    inheritedFrom = record?.name ?: owner.substringAfterLast('/'),
                    inherits = inheritsChannels
                )
            }
        }
    }
}

private fun InstalledApp.toAppInfo(
    connectionType: ConnectionType,
    serverId: Long?,
    systemApart: Boolean,
    inheritedFrom: String? = null,
    inherits: Boolean = false
) = AppInfo(
    packageName = packageName,
    name = name,
    isSystemApp = isSystemApp,
    isLaunchable = isLaunchable,
    connectionType = connectionType,
    path = path,
    serverId = serverId,
    inheritedFrom = inheritedFrom,
    listedUnderSystem = systemApart && !isRegular,
    inherits = inherits
)
