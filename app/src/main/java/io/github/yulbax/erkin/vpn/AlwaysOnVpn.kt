package io.github.yulbax.erkin.vpn

import android.content.Intent
import android.provider.Settings
import org.koin.core.annotation.Single

@Single
class AlwaysOnVpn {
    @Volatile
    private var probe: (() -> Boolean)? = null

    val active: Boolean get() = probe?.invoke() == true

    fun attach(probe: () -> Boolean) {
        this.probe = probe
    }

    fun detach() {
        probe = null
    }

    companion object {
        fun settingsIntent(): Intent = Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
