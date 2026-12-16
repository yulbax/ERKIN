package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRefresh
import io.github.yulbax.erkin.catalog.CatalogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PresetLoad { IDLE, LOADING, FAILED, LOADED }

class PresetChoices(private val store: CatalogStore, private val scope: CoroutineScope) {
    private val state = MutableStateFlow(PresetLoad.IDLE)

    val catalog: StateFlow<Catalog> = store.catalog

    val load: StateFlow<PresetLoad> = state.asStateFlow()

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
}
