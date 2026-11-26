package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.HomeCardPosition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ChannelUse
import io.github.yulbax.erkin.data.RoutedApps
import io.github.yulbax.erkin.ui.platform.platformNewAppsConnectionType
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.util.Telemetry
import io.github.yulbax.erkin.util.VpnLauncher
import io.github.yulbax.erkin.vpn.ConnectionStats
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.VpnState
import io.github.yulbax.erkin.vpn.VpnStateRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class ErkinUiState(
    val homeHintSeen: Boolean = true,
    val hasRoutedApps: Boolean = false,
    val hasVpnApps: Boolean = false,
    val hasByedpiApps: Boolean = false,
    val bypassLan: Boolean = false,
    val runsWithoutServer: Boolean = false,
    val cardPosition: HomeCardPosition = HomeCardPosition.DEFAULT
)

class ConnectionViewModel(
    private val vpnLauncher: VpnLauncher,
    vpnStateRepository: VpnStateRepository,
    stored: StoredDataCache,
    private val settingsRepository: SettingsRepository,
    private val commandBus: VpnCommandBus
) : ViewModel() {

    val uiState: StateFlow<ErkinUiState> = combine(stored.settings, stored.apps, ::erkinUiState)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000.milliseconds),
            stored.current.value?.let { erkinUiState(it.settings, it.apps) } ?: ErkinUiState()
        )

    private fun erkinUiState(settings: SettingsEntity, apps: List<App>): ErkinUiState {
        val use = ChannelUse.of(RoutedApps.from(apps), settings.newAppsConnectionType(platformNewAppsConnectionType))
        return ErkinUiState(settings.homeHintSeen, use.any, use.vpn, use.byeDpi, settings.bypassLan, use.withoutServer, settings.homeCardPosition())
    }

    init {
        viewModelScope.launch {
            vpnStateRepository.state.first { it is VpnState.Connected }
            if (!settingsRepository.settings.first().homeHintSeen) dismissHomeHint()
        }
    }

    fun dismissHomeHint() {
        viewModelScope.launch {
            settingsRepository.update { it.copy(homeHintSeen = true) }
        }
    }

    val state: StateFlow<VpnState> = vpnStateRepository.state
    val stats: StateFlow<ConnectionStats> = vpnStateRepository.stats

    fun startVpn() {
        Telemetry.logVpnToggle(connect = true)
        vpnLauncher.start()
    }

    fun stopVpn() {
        Telemetry.logVpnToggle(connect = false)
        commandBus.stop()
    }
}
