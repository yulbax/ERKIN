package io.github.yulbax.erkin.geodata

import io.github.yulbax.erkin.data.geo.GeoBaseDao
import io.github.yulbax.erkin.data.geo.GeoBaseEntity
import io.github.yulbax.erkin.rulelist.Downloaded
import io.github.yulbax.erkin.rulelist.FileDownload
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListException
import io.github.yulbax.erkin.rulelist.RuleListFailure
import io.github.yulbax.erkin.rulelist.SharedDownloads
import io.github.yulbax.erkin.rulelist.Transfer
import io.github.yulbax.erkin.vpn.DownloadRoute
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

interface GeoDataStore {
    fun installedAt(base: GeoBase): Long?

    fun stagingDir(): Path

    suspend fun install(base: GeoBase, source: Path): Set<String>
}

data class GeoBaseState(
    val updatedAt: Long? = null,
    val bytes: Long = 0,
    val codes: Int = 0,
    val error: RuleListError? = null,
    val downloading: Boolean = false
)

class GeoDatabase(
    private val store: GeoDataStore,
    private val dao: GeoBaseDao,
    private val route: DownloadRoute = DownloadRoute(),
    private val urlOf: (GeoBase) -> String = GeoBase::url,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {
    private val flights = SharedDownloads<GeoBase, Result<Unit>>()
    private val downloading = MutableStateFlow(emptySet<GeoBase>())
    private val revision = MutableStateFlow(0)

    val active: Flow<Set<GeoBase>> = downloading

    val states: Flow<Map<GeoBase, GeoBaseState>> =
        combine(dao.observeAll(), revision, downloading) { records, _, running ->
            val byBase = records.mapNotNull { record -> GeoBase.fromWire(record.base)?.let { it to record } }.toMap()
            (byBase.keys + running).associateWith { base ->
                val record = byBase[base]
                GeoBaseState(
                    updatedAt = store.installedAt(base),
                    bytes = record?.bytes ?: 0,
                    codes = record?.codes?.let(::codesOf)?.let(GeoCode::count) ?: 0,
                    error = record?.failure?.let(RuleListFailure::fromWire)?.let { RuleListError(it, record.failureDetail) },
                    downloading = base in running
                )
            }
        }.flowOn(Dispatchers.IO)

    val inventories: Flow<GeoInventory> =
        combine(dao.observeAll(), revision) { records, _ -> inventoryOf(records) }.flowOn(Dispatchers.IO)

    suspend fun inventory(): GeoInventory = withContext(Dispatchers.IO) { inventoryOf(dao.observeAll().first()) }

    private fun inventoryOf(records: List<GeoBaseEntity>): GeoInventory =
        GeoInventory(
            records
                .mapNotNull { record -> GeoBase.fromWire(record.base)?.let { it to record } }
                .filter { (base, _) -> store.installedAt(base) != null }
                .associate { (base, record) -> base to codesOf(record.codes) }
        )

    suspend fun download(base: GeoBase, onTransfer: (Transfer) -> Unit = {}): Result<Unit> =
        flights.run(base, onTransfer) { report -> fetchBase(base, report) }

    private suspend fun fetchBase(base: GeoBase, report: (Transfer) -> Unit): Result<Unit> {
        downloading.update { it + base }
        return try {
            withContext(Dispatchers.IO) { fetch(base, report) }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val failure = error as? RuleListException ?: RuleListException(RuleListFailure.DOWNLOAD, error.message ?: error::class.simpleName)
            withContext(Dispatchers.IO) {
                val record = dao.get(base.wire) ?: GeoBaseEntity(base.wire)
                dao.upsert(record.copy(failure = failure.failure.wire, failureDetail = failure.detail))
            }
            Result.failure(failure)
        } finally {
            revision.update { it + 1 }
            downloading.update { it - base }
        }
    }

    suspend fun refreshStale(bases: Collection<GeoBase>): Boolean {
        val before = inventory()
        val stale = withContext(Dispatchers.IO) {
            bases.filter { base -> before.installed(base) && nowMs() - (dao.get(base.wire)?.checkedAt ?: 0) >= REFRESH_AFTER.inWholeMilliseconds }
        }
        coroutineScope { stale.map { async { download(it) } }.awaitAll() }
        return inventory() != before
    }

    private suspend fun fetch(base: GeoBase, report: (Transfer) -> Unit) {
        val record = dao.get(base.wire) ?: GeoBaseEntity(base.wire)
        val dir = FileDownload.directory(store.stagingDir())
        val staged = Path(dir, base.fileName + DOWNLOAD_SUFFIX)
        try {
            val etag = record.etag.takeIf { store.installedAt(base) != null }
            when (val result = FileDownload.save(route, urlOf(base), staged, MAX_BYTES, etag, report)) {
                Downloaded.Unchanged -> dao.upsert(record.copy(checkedAt = nowMs(), failure = null, failureDetail = null))
                is Downloaded.Saved -> {
                    val bytes = SystemFileSystem.metadataOrNull(staged)?.size ?: 0
                    val codes = install(base, staged)
                    dao.upsert(
                        record.copy(
                            codes = codes.sorted().joinToString(CODE_SEPARATOR),
                            bytes = bytes,
                            etag = result.etag,
                            checkedAt = nowMs(),
                            failure = null,
                            failureDetail = null
                        )
                    )
                }
            }
        } finally {
            runCatching { SystemFileSystem.delete(staged, mustExist = false) }
        }
    }

    private suspend fun install(base: GeoBase, file: Path): Set<String> =
        try {
            store.install(base, file)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val failure = RuleListFailure.fromWire(error.message) ?: RuleListFailure.SAVE
            throw RuleListException(failure, error.message.takeIf { failure == RuleListFailure.SAVE })
        }

    private fun codesOf(joined: String): Set<String> = joined.split(CODE_SEPARATOR).filterTo(HashSet()) { it.isNotEmpty() }

    companion object {
        const val MAX_BYTES = 128L shl 20
        val REFRESH_AFTER = 24.hours
        const val CODE_SEPARATOR = "\n"
        private const val DOWNLOAD_SUFFIX = ".download"
    }
}
