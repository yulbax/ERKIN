package io.github.yulbax.erkin.vpn

import kotlin.concurrent.Volatile

enum class RecoveryStep { RECONNECT, REFRESH_SUBSCRIPTION }

class RecoveryLadder(private val reconnectsBeforeSwitch: Int = RECONNECTS_BEFORE_SWITCH) {
    @Volatile private var failedReconnects = 0

    fun next(): RecoveryStep {
        if (failedReconnects < reconnectsBeforeSwitch) {
            failedReconnects++
            return RecoveryStep.RECONNECT
        }
        failedReconnects = 0
        return RecoveryStep.REFRESH_SUBSCRIPTION
    }

    fun reset() {
        failedReconnects = 0
    }

    companion object {
        const val RECONNECTS_BEFORE_SWITCH = 1
    }
}
