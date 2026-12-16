package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.ConnectionType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.AppConfigBackup
import io.github.yulbax.erkin.data.BackupSelection
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.data.ImportResult
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.DnsList
import io.github.yulbax.erkin.vpn.core.DnsTransport
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import kotlinx.io.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.data.server.SubscriptionSchedule
import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.Hwid
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.HomeCardPosition
import io.github.yulbax.erkin.data.Palette
import io.github.yulbax.erkin.data.ThemeMode
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.BalancerMode

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val profiles: ProfileRepository,
    private val backupRepository: ConfigBackupRepository,
    private val serverRepository: ServerRepository,
    private val installedApps: InstalledAppsSource,
    private val deviceIdentity: DeviceIdentitySource,
    stored: StoredDataCache
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(stored.settings, stored.profile, ::uiStateOf)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000.milliseconds),
            stored.current.value?.let { uiStateOf(it.settings, it.profile) } ?: SettingsUiState()
        )

    val hwid: StateFlow<Hwid> = deviceIdentity.hwid
    val systemHwid: String = deviceIdentity.systemHwid

    fun setHwid(value: String): Boolean = deviceIdentity.replace(value)

    fun setAutoConnect(value: Boolean) = update { it.copy(autoConnect = value) }
    fun setMissesToSwitch(value: Int) = update { it.copy(missesToSwitch = value.coerceIn(ServerProbePolicy.MISSES_TO_SWITCH_RANGE)) }
    fun setBalancerMode(value: BalancerMode) = update { it.copy(balancerMode = value.wire) }
    fun setSubscriptionUpdateHours(value: Int) = update { it.copy(subscriptionUpdateHours = value) }
    fun setServerSort(value: ServerSort) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(serverSort = value.wire) }
            serverRepository.applySort()
        }
    }
    fun setHomeCardPosition(value: HomeCardPosition) = update { it.copy(homeCardPosition = value.wire) }

    fun setThemeMode(value: ThemeMode) = update { it.copy(themeMode = value.wire) }
    fun setPalette(value: Palette) = update { it.copy(palette = value.wire) }
    fun setNewAppsConnectionType(value: ConnectionType) {
        viewModelScope.launch {
            profiles.setNewApps(profiles.active().id, value, installedApps.installedApps.value)
        }
    }

    fun setMtu(value: Int) = updateNetwork { it.copy(mtu = value.coerceIn(NetworkOptions.MTU_RANGE)) }
    fun setIpv6Mode(value: Ipv6Mode) = updateNetwork { it.copy(ipv6Mode = value) }
    fun setDnsRemote(servers: List<String>): Boolean {
        val list = DnsList.normalize(servers, RemoteDns::normalize) ?: return false
        updateNetwork { it.copy(dnsRemote = list) }
        return true
    }
    fun setServiceDns(addresses: List<String>, system: Boolean): Boolean {
        val list = DnsList.normalize(addresses, ServiceDns::normalizeAddress) ?: return false
        updateNetwork { it.copy(serviceDns = ServiceDns(list, system)) }
        return true
    }
    fun setByeDpiDns(addresses: List<String>): Boolean {
        val list = DnsList.normalize(addresses, ByeDpiDns::normalizeAddress) ?: return false
        updateNetwork { it.copy(byeDpiDns = it.byeDpiDns.copy(addresses = list)) }
        return true
    }
    fun setByeDpiDnsEncrypted(value: Boolean) =
        updateNetwork { it.copy(byeDpiDns = it.byeDpiDns.copy(transport = DnsTransport.of(value))) }
    fun setSniff(value: Boolean) = updateNetwork { it.copy(sniff = value) }
    fun setBypassLan(value: Boolean) = updateNetwork { it.copy(bypassLan = value) }
    fun setBlockQuic(value: Boolean) = updateNetwork { it.copy(blockQuic = value) }
    fun setPreferredFingerprint(value: TlsFingerprint?) = updateNetwork { it.copy(preferredFingerprint = value) }

    fun exportConfig(selection: BackupSelection, onReady: (String) -> Unit) {
        viewModelScope.launch {
            try {
                onReady(backupRepository.export(selection))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
    }

    fun prepareImport(open: () -> Source?, onParsed: (AppConfigBackup?) -> Unit) {
        viewModelScope.launch {
            onParsed(backupRepository.inspect(open))
        }
    }

    fun applyImport(
        backup: AppConfigBackup,
        selection: BackupSelection,
        onResult: (ImportResult) -> Unit
    ) {
        viewModelScope.launch {
            onResult(backupRepository.apply(backup, selection))
            installedApps.refresh()
        }
    }

    private fun updateNetwork(transform: (NetworkOptions) -> NetworkOptions) {
        viewModelScope.launch {
            profiles.updateNetwork(profiles.active().id, transform)
        }
    }

    private fun update(transform: (SettingsEntity) -> SettingsEntity) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }
}

data class SettingsUiState(
    val autoConnect: Boolean = false,
    val missesToSwitch: Int = ServerProbePolicy.MISSES_TO_SWITCH,
    val balancerMode: BalancerMode = BalancerMode.DEFAULT,
    val serverSort: ServerSort = ServerSort.DEFAULT,
    val homeCardPosition: HomeCardPosition = HomeCardPosition.DEFAULT,
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val palette: Palette = Palette.DEFAULT,
    val newAppsConnectionType: ConnectionType = ConnectionType.DIRECT,
    val network: NetworkOptions = NetworkOptions.DEFAULT,
    val subscriptionUpdateHours: Int = SubscriptionSchedule.DEFAULT_HOURS
)

private fun uiStateOf(settings: SettingsEntity, profile: Profile) = SettingsUiState(
    autoConnect = settings.autoConnect,
    missesToSwitch = settings.missesBeforeSwitch(),
    balancerMode = settings.balancerMode(),
    serverSort = settings.serverSort(),
    homeCardPosition = settings.homeCardPosition(),
    themeMode = settings.themeMode(),
    palette = settings.palette(),
    newAppsConnectionType = profile.newApps,
    network = profile.network,
    subscriptionUpdateHours = settings.subscriptionUpdateHours
)
