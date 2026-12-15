package io.github.yulbax.erkin.rulelist

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class Transfer(val done: Long, val total: Long?) {
    val fraction: Float
        get() = total?.takeIf { it > 0 }?.let { (done.toFloat() / it).coerceIn(0f, 1f) } ?: 0f

    fun finished(): Transfer = (total ?: done).let { Transfer(it, it) }
}

class Transfers(count: Int, private val onChange: (Transfer) -> Unit) {
    private val parts = MutableStateFlow(List<Transfer?>(count) { null })

    fun part(index: Int): (Transfer) -> Unit = { transfer -> set(index) { transfer } }

    fun finish(index: Int) = set(index) { it?.finished() ?: Transfer(0, 0) }

    private fun set(index: Int, change: (Transfer?) -> Transfer) {
        val sized = parts.updateAndGet { list -> list.toMutableList().also { it[index] = change(it[index]) } }
            .filterNotNull()
            .filter { it.total != null }
        onChange(Transfer(sized.sumOf { it.done }, sized.takeIf { it.isNotEmpty() }?.sumOf { it.total ?: 0 }))
    }
}

class SharedDownloads<K, T>(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
    private class Flight<T>(val transfer: StateFlow<Transfer?>, val result: Deferred<T>)

    private val lock = Mutex()
    private val running = HashMap<K, Flight<T>>()

    suspend fun run(key: K, onTransfer: (Transfer) -> Unit = {}, work: suspend (report: (Transfer) -> Unit) -> T): T {
        val flight = lock.withLock { running.getOrPut(key) { start(key, work) } }
        return coroutineScope {
            val watcher = launch { flight.transfer.filterNotNull().collect(onTransfer) }
            try {
                flight.result.await()
            } finally {
                watcher.cancel()
                flight.transfer.value?.let(onTransfer)
            }
        }
    }

    suspend fun awaitRunning(key: K) {
        lock.withLock { running[key] }?.result?.join()
    }

    private fun start(key: K, work: suspend (report: (Transfer) -> Unit) -> T): Flight<T> {
        val transfer = MutableStateFlow<Transfer?>(null)
        val result = scope.async {
            try {
                work { transfer.value = it }
            } finally {
                withContext(NonCancellable) { lock.withLock { running.remove(key) } }
            }
        }
        return Flight(transfer, result)
    }
}
