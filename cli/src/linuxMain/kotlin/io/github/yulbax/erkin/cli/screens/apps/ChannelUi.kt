package io.github.yulbax.erkin.cli.screens.apps

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.data.ConnectionType

internal val ConnectionType.label: Text
    get() = when (this) {
        ConnectionType.BLOCK -> Text.connection_type_block
        ConnectionType.BYPASS -> Text.connection_type_bypass
        ConnectionType.DIRECT -> Text.connection_type_direct
        ConnectionType.BYEDPI -> Text.connection_type_byedpi
        ConnectionType.VPN -> Text.connection_type_vpn
    }

internal val ConnectionType.hint: Text
    get() = when (this) {
        ConnectionType.BLOCK -> Text.apps_hint_block
        ConnectionType.BYPASS -> Text.apps_hint_bypass_desktop
        ConnectionType.DIRECT -> Text.apps_hint_direct
        ConnectionType.BYEDPI -> Text.apps_hint_byedpi
        ConnectionType.VPN -> Text.apps_hint_vpn
    }

internal fun ConnectionType.color(): UInt = Theme.current.accent(this) ?: Theme.current.onSurfaceVariant
