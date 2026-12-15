package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.rulelist.InstalledRuleList
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.rulelist.Transfer
import io.github.yulbax.erkin.rulelist.Transfers
import io.github.yulbax.erkin.util.AppLog
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

interface RuleDownloads {
    fun installed(url: String): InstalledRuleList?

    suspend fun inventory(): GeoInventory

    suspend fun fetch(pending: PendingDownloads, onTransfer: (Transfer) -> Unit)

    data object None : RuleDownloads {
        override fun installed(url: String): InstalledRuleList? = null

        override suspend fun inventory(): GeoInventory = GeoInventory()

        override suspend fun fetch(pending: PendingDownloads, onTransfer: (Transfer) -> Unit) = Unit
    }
}

class StoredRuleDownloads(
    private val lists: RuleListDatabase,
    private val geo: GeoDatabase,
    private val log: AppLog
) : RuleDownloads {
    override fun installed(url: String): InstalledRuleList? = lists.installed(url)

    override suspend fun inventory(): GeoInventory = geo.inventory()

    override suspend fun fetch(pending: PendingDownloads, onTransfer: (Transfer) -> Unit) {
        val transfers = Transfers(pending.bases.size + pending.lists.size + pending.managed.size, onTransfer)
        var next = 0
        coroutineScope {
            fun step(name: String, work: suspend (report: (Transfer) -> Unit) -> Boolean) {
                val index = next++
                launch {
                    val started = TimeSource.Monotonic.markNow()
                    var received = Transfer(0, null)
                    var lastByte = Duration.ZERO
                    fun sizes() = "${received.done / KB} of ${received.total?.let { "${it / KB}" } ?: "?"} KB"
                    val loaded = try {
                        work { transfer ->
                            if (transfer.done != received.done) lastByte = started.elapsedNow()
                            received = transfer
                            transfers.part(index)(transfer)
                        }
                    } catch (cancelled: CancellationException) {
                        log.i(TAG, "$name: round cancelled after ${started.elapsedNow().inWholeMilliseconds} ms at ${sizes()}")
                        throw cancelled
                    }
                    transfers.finish(index)
                    val outcome = if (loaded) "ready" else "failed"
                    log.i(
                        TAG,
                        "$name: ${sizes()}, last byte at ${lastByte.inWholeMilliseconds} ms, " +
                            "$outcome after ${started.elapsedNow().inWholeMilliseconds} ms"
                    )
                }
            }
            pending.bases.forEach { base -> step(base.wire) { geo.download(base, it).isSuccess } }
            pending.lists.forEach { url -> step(PendingDownloads.fileNameOf(url)) { lists.download(url, it).isSuccess } }
            pending.managed.forEach { list ->
                step(PendingDownloads.fileNameOf(list.url)) { lists.refreshManaged(listOf(list), onTransfer = it) }
            }
        }
    }

    private companion object {
        const val TAG = "RuleDownloads"
        const val KB = 1024
    }
}
