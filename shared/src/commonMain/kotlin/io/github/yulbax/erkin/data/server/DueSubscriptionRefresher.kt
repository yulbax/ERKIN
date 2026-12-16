package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.util.AppLog
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DueSubscriptionRefresher(
    private val repository: ServerRepository,
    private val settings: SettingsRepository,
    private val log: AppLog,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {
    private val mutex = Mutex()
    private val failedAt = mutableMapOf<Long, Long>()

    suspend fun refreshDue() = mutex.withLock {
        val fallbackHours = settings.settings.first().subscriptionUpdateHours
        val due = repository.groups.first().filter { SubscriptionSchedule.isDue(it, nowMs(), failedAt[it.id], fallbackHours) }
        due.groupBy { it.url }.values.forEach { copies -> refresh(copies.map { it.id }) }
    }

    private suspend fun refresh(ids: List<Long>) {
        val id = ids.first()
        val result = try {
            repository.refreshSubscription(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w(TAG, "scheduled refresh of subscription $id failed", e)
            ids.forEach { failedAt[it] = nowMs() }
            return
        }
        when (result) {
            is ServerOperationResult.SubscriptionSynced, is ServerOperationResult.Success,
            is ServerOperationResult.SubscriptionExists -> {
                ids.forEach(failedAt::remove)
                log.i(TAG, "scheduled refresh of subscription $id done")
            }
            ServerOperationResult.EmptySubscription, ServerOperationResult.InvalidLink,
            is ServerOperationResult.FetchFailed, is ServerOperationResult.Refused -> {
                ids.forEach { failedAt[it] = nowMs() }
                log.w(TAG, "scheduled refresh of subscription $id did not succeed: $result")
            }
        }
    }

    private companion object {
        const val TAG = "SubscriptionRefresh"
    }
}
