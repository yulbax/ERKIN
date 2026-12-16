package io.github.yulbax.erkin.data.server

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

object SubscriptionSchedule {
    const val DEFAULT_HOURS = 24
    val HOURS_CHOICES: List<Int> = listOf(1, 3, 6, 12, 24, 48, 72, 168)
    private const val MIN_HOURS = 1
    private val retryAfter = 1.hours

    fun intervalHours(updateHours: Int?, fallbackHours: Int): Int = (updateHours ?: fallbackHours).coerceAtLeast(MIN_HOURS)

    fun interval(updateHours: Int?, fallbackHours: Int): Duration = intervalHours(updateHours, fallbackHours).hours

    fun isDue(group: ServerGroupEntity, nowMs: Long, failedAtMs: Long?, fallbackHours: Int): Boolean {
        if (group.kind !is GroupKind.Subscription) return false
        val sinceUpdate = (nowMs - group.updatedAt).coerceAtLeast(0)
        val sinceFailure = failedAtMs?.let { (nowMs - it).coerceAtLeast(0) }
        return sinceUpdate >= interval(group.updateHours, fallbackHours).inWholeMilliseconds &&
            (sinceFailure == null || sinceFailure >= retryAfter.inWholeMilliseconds)
    }
}
