package io.github.yulbax.erkin.ui.platform

import io.github.yulbax.erkin.data.ConnectionType

expect val platformNewAppsConnectionType: ConnectionType

expect val supportsSystemAppsFilter: Boolean
