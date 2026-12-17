package io.github.yulbax.erkin.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import io.github.yulbax.erkin.ui.widget.widgetInputs
import io.github.yulbax.erkin.vpn.VpnStateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import org.koin.core.annotation.Single

@Single
class ConnectionWidgetUpdates(
    private val context: Context,
    private val states: VpnStateRepository,
    private val stored: StoredDataCache
) {
    fun launchIn(scope: CoroutineScope) {
        scope.launch {
            widgetInputs(states, stored).conflate().collect { ConnectionWidget().updateAll(context) }
        }
    }
}
