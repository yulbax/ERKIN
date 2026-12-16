package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.vpn.VpnCommandBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class GeoChoices(private val database: GeoDatabase, private val commandBus: VpnCommandBus, private val scope: CoroutineScope) {
    val inventory: StateFlow<GeoInventory> =
        database.inventories.stateIn(scope, SharingStarted.WhileSubscribed(5_000.milliseconds), GeoInventory())

    val states: StateFlow<Map<GeoBase, GeoBaseState>> =
        database.states.stateIn(scope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptyMap())

    fun download(base: GeoBase, onResult: (Throwable?) -> Unit = {}) {
        scope.launch {
            val result = database.download(base)
            if (result.isSuccess) commandBus.reload()
            onResult(result.exceptionOrNull())
        }
    }
}
