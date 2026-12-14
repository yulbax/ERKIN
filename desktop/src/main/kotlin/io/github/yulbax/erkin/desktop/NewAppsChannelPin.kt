package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.ConnectionType

object NewAppsChannelPin {
    private val EARLIER_DEFAULT = ConnectionType.DIRECT

    fun channelFor(upgrading: Boolean, platformDefault: ConnectionType): ConnectionType =
        if (upgrading) EARLIER_DEFAULT else platformDefault
}
