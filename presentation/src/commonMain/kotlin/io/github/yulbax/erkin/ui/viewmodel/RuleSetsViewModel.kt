package io.github.yulbax.erkin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class RuleSetsViewModel(
    private val ruleListDatabase: RuleListDatabase,
    private val geoDatabase: GeoDatabase,
    private val ruleRepository: RoutingRuleRepository,
    private val profiles: ProfileRepository,
    private val commandBus: VpnCommandBus,
    vpnStateRepository: VpnStateRepository,
    installedApps: InstalledAppsSource,
    probeResults: ProbeResults,
    stored: StoredDataCache
) : ViewModel() {

    val apps: StateFlow<List<RuleAppChoice>> = ruleAppChoicesOf(installedApps, stored)

    val appSearch = AppSearch(installedApps, apps.map { choices -> choices.map { it.packageName } }, viewModelScope)

    val serverChoices: StateFlow<ServerChoices> = serverChoicesOf(stored, vpnStateRepository, probeResults)

    val states: StateFlow<Map<String, RuleListState>> =
        ruleListDatabase.states.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    val geoStates: StateFlow<Map<GeoBase, GeoBaseState>> =
        geoDatabase.states.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    val usage: StateFlow<Map<String, List<RoutingRuleEntity>>> = ruleRepository.byRuleSet
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    fun normalizeLink(raw: String): String? = RuleValues.Link.normalize(raw)

    fun add(source: RuleListSource, name: String? = null, onResult: (Throwable?) -> Unit) {
        viewModelScope.launch {
            val result = ruleListDatabase.add(source, name?.trim()?.takeIf { it.isNotEmpty() })
            if (result.isSuccess) commandBus.reload()
            onResult(result.exceptionOrNull())
        }
    }

    fun addAll(sources: List<RuleListSource>, onResult: (Throwable?) -> Unit) {
        viewModelScope.launch {
            val failure = sources.firstNotNullOfOrNull { ruleListDatabase.add(it, null).exceptionOrNull() }
            commandBus.reload()
            onResult(failure)
        }
    }

    fun update(url: String, onResult: (Throwable?) -> Unit) {
        viewModelScope.launch {
            val result = ruleListDatabase.download(url)
            if (result.isSuccess) commandBus.reload()
            onResult(result.exceptionOrNull())
        }
    }

    fun updateGeo(base: GeoBase, onResult: (Throwable?) -> Unit) {
        viewModelScope.launch {
            val result = geoDatabase.download(base)
            if (result.isSuccess) commandBus.reload()
            onResult(result.exceptionOrNull())
        }
    }

    fun rename(url: String, name: String) {
        viewModelScope.launch { ruleListDatabase.rename(url, name) }
    }

    fun delete(url: String, rules: List<RoutingRuleEntity>) {
        viewModelScope.launch(Dispatchers.IO) {
            ruleRepository.delete(rules)
            ruleListDatabase.delete(url)
            commandBus.reload()
        }
    }

    fun createRule(match: RuleMatch, raw: String, target: RuleTarget, serverId: Long?, app: String?, companions: List<String> = emptyList()) {
        viewModelScope.launch(Dispatchers.IO) {
            val profile = profiles.active().id
            ruleRepository.add(profile, match, raw, target, serverId, app)
            companions.forEach { url -> ruleRepository.add(profile, RuleMatch.RULE_SET, url, target, serverId, app) }
        }
    }
}
