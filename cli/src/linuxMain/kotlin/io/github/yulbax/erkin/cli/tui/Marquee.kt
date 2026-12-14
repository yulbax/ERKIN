package io.github.yulbax.erkin.cli.tui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

class Marquee {
    private var text = ""
    private var since = TimeSource.Monotonic.markNow()
    private val scrolling = MutableStateFlow(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val ticks: Flow<Unit> = scrolling.flatMapLatest { active ->
        if (active) flow {
            while (true) {
                delay(STEP)
                emit(Unit)
            }
        } else emptyFlow()
    }

    fun frame(value: String, width: Int): String {
        if (value != text) {
            text = value
            since = TimeSource.Monotonic.markNow()
        }
        scrolling.value = value.length > width
        if (value.length <= width) return value
        val loop = value + GAP
        val tick = (since.elapsedNow() / STEP).toInt()
        val shift = (tick % (PAUSE_STEPS + loop.length) - PAUSE_STEPS).coerceAtLeast(0)
        return (loop + value).substring(shift, shift + width)
    }

    private companion object {
        val STEP = 300.milliseconds
        const val PAUSE_STEPS = 10
        const val GAP = "   ·   "
    }
}
