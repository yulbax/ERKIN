package io.github.yulbax.erkin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.vpn.VpnCommandBus
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RuleListRefreshViewModel(
    ruleListDatabase: RuleListDatabase,
    serverRepository: ServerRepository,
    commandBus: VpnCommandBus
) : ViewModel() {
    init {
        viewModelScope.launch {
            if (ruleListDatabase.refreshStale()) commandBus.reload()
            serverRepository.groups
                .map { groups -> groups.filter { it.rulesEnabled }.flatMap { it.subscriptionRules?.managedLists.orEmpty() }.toSet() }
                .distinctUntilChanged()
                .collectLatest { lists -> if (ruleListDatabase.refreshManaged(lists)) commandBus.reload() }
        }
    }
}
