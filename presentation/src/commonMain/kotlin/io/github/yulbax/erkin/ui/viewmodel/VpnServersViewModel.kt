package io.github.yulbax.erkin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.data.AppEntity
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.server.ServerBindings
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerTree
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.vpn.ExitCountry
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.GroupHealth
import io.github.yulbax.erkin.vpn.core.ProbeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class RuleUse(val rule: RoutingRuleEntity, val app: AppEntity?)

data class MainServerUse(val server: ServerEntity, val wholeGroup: ServerGroupEntity? = null)

data class BoundServerUse(val server: ServerEntity, val apps: List<AppEntity> = emptyList(), val rules: List<RuleUse> = emptyList())

data class VpnServersInUse(val main: MainServerUse? = null, val bound: List<BoundServerUse> = emptyList()) {
    val testable: List<Long> get() = listOfNotNull(main?.takeIf { it.wholeGroup == null }?.server?.id) + bound.map { it.server.id }

    fun anyDown(choices: ServerChoices): Boolean = bound.any { choices.responds(it.server.id) == false }
}

data class MainServerHealth(
    val up: Boolean = false,
    val country: ExitCountry = ExitCountry.Unknown,
    val group: GroupHealth? = null,
    val balancerMode: BalancerMode = BalancerMode.DEFAULT
)

internal fun vpnServersInUse(profile: Profile, tree: ServerTree, known: List<AppEntity>): VpnServersInUse {
    val main = tree.selected ?: return VpnServersInUse()
    val byId = known.associateBy { it.packageName }
    val bindings = ServerBindings.of(tree.main, profile.channels, profile.rules) { it.toRule()?.serverId }
    return VpnServersInUse(
        main = MainServerUse(main, tree.wholeGroup),
        bound = tree.servers.filter { it.id in bindings.serverIds }.map { server ->
            BoundServerUse(
                server = server,
                apps = bindings.apps[server.id].orEmpty().mapNotNull(byId::get).sortedBy { it.name.lowercase() },
                rules = bindings.rules[server.id].orEmpty().map { RuleUse(it, it.app?.let(byId::get)) }
            )
        }
    )
}

fun MainServerUse.responds(choices: ServerChoices, health: MainServerHealth): Boolean? = when {
    wholeGroup != null -> health.group?.let { it.alive > 0 }
    health.up -> true
    else -> when (choices.resultOf(server.id)) {
        null, is ProbeResult.Answered, ProbeResult.NeedsConnection -> null
        is ProbeResult.NoAnswer, ProbeResult.LoginRejected, ProbeResult.AccessDenied -> false
    }
}

fun MainServerUse.exit(health: MainServerHealth): ExitCountry = when {
    wholeGroup != null && !health.balancerMode.usesOneServer -> ExitCountry.Unknown
    health.country is ExitCountry.Known && !health.up -> ExitCountry.Unknown
    else -> health.country
}

class VpnServersViewModel(
    private val profiles: ProfileRepository,
    ruleListDatabase: RuleListDatabase,
    catalogStore: CatalogStore,
    private val states: VpnStateRepository,
    probeResults: ProbeResults,
    stored: StoredDataCache
) : ViewModel() {

    val choices: StateFlow<ServerChoices> = serverChoicesOf(stored, states, probeResults)

    val inUse: StateFlow<VpnServersInUse> = combine(stored.profile, stored.tree, profiles.knownApps, ::vpnServersInUse)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), VpnServersInUse())

    val mainHealth: StateFlow<MainServerHealth> = combine(states.stats, stored.settings) { stats, settings ->
        MainServerHealth(stats.vpnUp, stats.vpnCountry, stats.groupHealth, settings.balancerMode())
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), MainServerHealth())

    val listStates: StateFlow<Map<String, RuleListState>> =
        ruleListDatabase.states.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyMap())

    val catalog: StateFlow<Catalog> = catalogStore.catalog

    fun refreshExit() = states.refreshExit()

    fun replace(use: BoundServerUse, serverId: Long?) {
        viewModelScope.launch(Dispatchers.IO) { profiles.replaceServer(profiles.active().id, from = use.server.id, to = serverId) }
    }

    private companion object {
        val STOP_TIMEOUT = 5_000.milliseconds
    }
}
