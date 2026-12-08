package io.github.yulbax.erkin.vpn

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

object ServerProbePolicy {
    val TIMEOUT: Duration = 10_000.milliseconds
    const val MISSES_TO_UNREACHABLE = 2
    const val FAILURES_TO_RECOVER = 2
    const val MISSES_TO_SWITCH = 3
    val MISSES_TO_SWITCH_RANGE: IntRange = 1..5
    val CHECK_INTERVAL: Duration = 15_000.milliseconds
    val RETRY_DELAY: Duration = 3_000.milliseconds
}
