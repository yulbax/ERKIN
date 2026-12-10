package io.github.yulbax.erkin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.ProxyChain
import io.github.yulbax.erkin.data.profile.ServerKind
import io.github.yulbax.erkin.data.profile.kind
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.VpnStateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

class ChainsViewModel(
    private val profileRepository: ProfileRepository,
    private val settingsRepository: SettingsRepository,
    vpnStateRepository: VpnStateRepository,
    probeResults: ProbeResults,
    stored: StoredDataCache
) : ViewModel() {

    val serverChoices: StateFlow<ServerChoices> = serverChoicesOf(stored, vpnStateRepository, probeResults)

    val hintSeen: StateFlow<Boolean> = stored.settings
        .map { it.chainsHintSeen }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), stored.current.value?.settings?.chainsHintSeen ?: true)

    fun dismissHint() {
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.update { it.copy(chainsHintSeen = true) }
        }
    }

    val profiles: StateFlow<List<ProfileEntity>> =
        stored.profiles.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), stored.current.value?.profiles.orEmpty())

    fun save(existing: ProfileEntity?, name: String, chain: ProxyChain, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(withContext(Dispatchers.IO) { profileRepository.saveChain(existing, name, chain) })
        }
    }

    fun reorder(chains: List<Long>) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.reorderChains(chains) }
    }

    fun delete(chains: List<ProfileEntity>) {
        val targets = chains.filter { it.kind is ServerKind.Chain }
        if (targets.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) { profileRepository.delete(targets) }
    }
}
