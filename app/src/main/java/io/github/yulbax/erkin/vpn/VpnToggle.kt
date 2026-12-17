package io.github.yulbax.erkin.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import io.github.yulbax.erkin.MainActivity
import org.koin.core.annotation.Single

sealed interface VpnPress {
    class Open(val intent: Intent) : VpnPress

    class Service(val intent: Intent, val foreground: Boolean) : VpnPress {
        fun send(context: Context) {
            if (foreground) ContextCompat.startForegroundService(context, intent) else context.startService(intent)
        }
    }
}

@Single
class VpnToggle(private val states: VpnStateRepository, private val alwaysOnVpn: AlwaysOnVpn) {
    fun press(context: Context): VpnPress {
        val on = states.state.value.isOn
        return when {
            on && alwaysOnVpn.active -> VpnPress.Open(AlwaysOnVpn.settingsIntent())
            on -> VpnPress.Service(ErkinVpnService.quitIntent(context), foreground = false)
            VpnService.prepare(context) != null -> VpnPress.Open(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else -> VpnPress.Service(ErkinVpnService.startIntent(context), foreground = true)
        }
    }
}

internal val VpnState.isOn: Boolean get() = this is VpnState.Connecting || isActive
