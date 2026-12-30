package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class RulesViewModel(
    private val repository: RoutingRuleRepository,
    private val profiles: ProfileRepository,
    private val settingsRepository: SettingsRepository,
    ruleListDatabase: RuleListDatabase,
    library: CatalogLibrary,
    catalogStore: CatalogStore,
    geoDatabase: GeoDatabase,
    commandBus: VpnCommandBus,
    vpnStateRepository: VpnStateRepository,
    installedApps: InstalledAppsSource,
    probeResults: ProbeResults,
    stored: StoredDataCache
) : ViewModel() {

    val apps: StateFlow<List<RuleAppChoice>> = ruleAppChoicesOf(installedApps, stored)

    val appSearch = AppSearch(installedApps, apps.map { choices -> choices.map { it.packageName } }, viewModelScope)

    val serverChoices: StateFlow<ServerChoices> = serverChoicesOf(stored, vpnStateRepository, probeResults)

    val geo = GeoChoices(geoDatabase, commandBus, viewModelScope)

    val presets = PresetChoices(catalogStore, library, viewModelScope)

    val catalog: StateFlow<Catalog> = presets.catalog

    val rules: StateFlow<List<SavedRule>> =
        stored.profile.map { it.rules }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    val listStates: StateFlow<Map<String, RuleListState>> =
        ruleListDatabase.states.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    val catalogSets: StateFlow<List<CatalogRuleSet>> =
        library.added.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyList())

    val hintSeen: StateFlow<Boolean> = settingsRepository.settings
        .map { it.rulesHintSeen }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), true)

    fun dismissHint() {
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.update { it.copy(rulesHintSeen = true) }
        }
    }

    fun save(existing: Long?, rule: RoutingRule) {
        viewModelScope.launch(Dispatchers.IO) {
            if (existing == null) repository.add(profiles.active().id, rule) else repository.update(existing, rule)
        }
    }

    fun setTarget(saved: SavedRule, target: RuleTarget) {
        viewModelScope.launch(Dispatchers.IO) { repository.setRoute(saved.id, target, saved.rule.serverId) }
    }

    fun setServer(saved: SavedRule, serverId: Long?) {
        viewModelScope.launch(Dispatchers.IO) { repository.setRoute(saved.id, RuleTarget.VPN, serverId) }
    }

    fun delete(rules: List<SavedRule>) {
        viewModelScope.launch(Dispatchers.IO) { repository.delete(rules.map { it.id }) }
    }

    fun reorder(ids: List<Long>) {
        viewModelScope.launch(Dispatchers.IO) { repository.reorder(ids) }
    }
}
