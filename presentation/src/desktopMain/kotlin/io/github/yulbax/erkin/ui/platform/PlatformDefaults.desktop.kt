package io.github.yulbax.erkin.ui.platform

import io.github.yulbax.erkin.data.ConnectionType

object DesktopAppDefaults {
    @Volatile var newAppsConnectionType: ConnectionType = ConnectionType.VPN
        private set

    fun install(newAppsConnectionType: ConnectionType) {
        this.newAppsConnectionType = newAppsConnectionType
    }
}

actual val platformNewAppsConnectionType: ConnectionType get() = DesktopAppDefaults.newAppsConnectionType

actual val supportsSystemAppsFilter: Boolean = false
