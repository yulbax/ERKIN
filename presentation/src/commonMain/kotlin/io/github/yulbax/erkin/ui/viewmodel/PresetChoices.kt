package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogRefresh
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.vpn.core.RuleCondition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

enum class PresetLoad { IDLE, LOADING, FAILED, LOADED }

enum class PresetFetch {
    NONE, ON_PICK, DOWNLOADING, READY;

    companion object {
        fun of(set: CatalogRuleSet, state: CatalogSetState?): PresetFetch = when {
            !set.downloadable -> NONE
            state?.downloading == true -> DOWNLOADING
            state?.ready == true -> READY
            else -> ON_PICK
        }
    }
}

class PresetChoices(private val store: CatalogStore, private val library: CatalogLibrary, private val scope: CoroutineScope) {
    private val state = MutableStateFlow(PresetLoad.IDLE)

    val catalog: StateFlow<Catalog> = store.catalog

    val load: StateFlow<PresetLoad> = state.asStateFlow()

    val downloads: StateFlow<Map<String, CatalogSetState>> =
        library.states.stateIn(scope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    fun ensure() {
        if (state.value == PresetLoad.IDLE && catalog.value.presetGroups.isEmpty()) retry()
    }

    fun retry() {
        if (state.value == PresetLoad.LOADING) return
        state.value = PresetLoad.LOADING
        scope.launch {
            state.value = if (store.refreshNow() == CatalogRefresh.FAILED) PresetLoad.FAILED else PresetLoad.LOADED
        }
    }

    fun fetchAdded(before: List<RuleCondition>, after: List<RuleCondition>) {
        (after - before.toSet()).mapNotNull { catalog.value.preset(it.match, it.value) }.forEach(::fetch)
    }

    private fun fetch(set: CatalogRuleSet) {
        if (PresetFetch.of(set, downloads.value[set.id]) != PresetFetch.ON_PICK) return
        scope.launch { library.add(set) }
    }
}
