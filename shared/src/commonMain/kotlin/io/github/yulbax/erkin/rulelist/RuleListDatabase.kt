package io.github.yulbax.erkin.rulelist

import io.github.yulbax.erkin.data.server.ManagedList
import io.github.yulbax.erkin.data.rules.RuleListDao
import io.github.yulbax.erkin.data.rules.RuleListEntity
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleSetFormat
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import kotlin.time.Clock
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readLine
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlin.time.Duration.Companion.milliseconds

interface RuleListStore {
    fun installedAt(fileName: String): Long?

    fun stagingDir(): Path

    suspend fun install(key: String, source: Path, format: RuleSetFormat, kind: RuleSetKind?): InstalledSet

    suspend fun remove(fileName: String)
}

data class InstalledSet(val kind: RuleSetKind, val count: Long)

data class InstalledRuleList(val kinds: Set<RuleSetKind>, val updatedAt: Long)

data class RuleListState(
    val name: String? = null,
    val installed: InstalledRuleList? = null,
    val title: String? = null,
    val entries: Long = 0,
    val error: RuleListError? = null,
    val downloading: Boolean = false
) {
    val failed: Boolean get() = !downloading && error != null
}

class RuleListDatabase(
    private val store: RuleListStore,
    private val dao: RuleListDao,
    private val route: DownloadRoute = DownloadRoute()
) {
    private val flights = SharedDownloads<String, Result<Unit>>()
    private val downloading = MutableStateFlow(emptySet<String>())
    private val revision = MutableStateFlow(0)

    val changes: Flow<Int> = revision

    val states: Flow<Map<String, RuleListState>> =
        combine(dao.observeAll(), revision, downloading) { records, _, active ->
            val byUrl = records.associateBy { it.source }
            (byUrl.keys + active).associateWith { url ->
                val record = byUrl[url]
                RuleListState(
                    name = record?.name,
                    installed = installed(url),
                    title = record?.title,
                    entries = record?.entries ?: 0,
                    error = record?.failure?.let(RuleListFailure::fromWire)?.let { RuleListError(it, record.failureDetail) },
                    downloading = url in active
                )
            }
        }.flowOn(Dispatchers.IO)

    fun installed(url: String): InstalledRuleList? {
        val files = RuleSetKind.entries.mapNotNull { kind ->
            store.installedAt(RuleLists.fileName(url, kind))?.let { kind to it }
        }
        if (files.isEmpty()) return null
        return InstalledRuleList(kinds = files.mapTo(HashSet()) { it.first }, updatedAt = files.maxOf { it.second })
    }

    fun entries(url: String, kind: RuleSetKind): Long? = try {
        SystemFileSystem.source(countFile(url, kind)).buffered().use { it.readString() }.trim().toLongOrNull()
    } catch (_: Exception) {
        null
    }

    suspend fun add(source: RuleListSource, name: String? = null): Result<Unit> {
        withContext(Dispatchers.IO) {
            dao.insertIfAbsent(RuleListEntity(source = source.url, name = name, kind = source.kind?.behavior))
        }
        return download(source.url)
    }

    suspend fun download(url: String, onTransfer: (Transfer) -> Unit = {}): Result<Unit> =
        flights.run(url, onTransfer) { report -> fetchList(url, report) }

    private suspend fun fetchList(url: String, report: (Transfer) -> Unit): Result<Unit> {
        downloading.update { it + url }
        return try {
            withContext(Dispatchers.IO) {
                val record = dao.get(url) ?: RuleListEntity(url)
                val installation = install(RuleListSource(url, RuleSetKind.fromBehavior(record.kind)), prune = true, report)
                dao.upsert(record.copy(title = installation.title, entries = installation.entries, failure = null, failureDetail = null))
            }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val failure = error as? RuleListException ?: RuleListException(RuleListFailure.DOWNLOAD, error.message ?: error::class.simpleName)
            withContext(Dispatchers.IO) {
                val record = dao.get(url) ?: RuleListEntity(url)
                dao.upsert(record.copy(failure = failure.failure.wire, failureDetail = failure.detail))
            }
            Result.failure(failure)
        } finally {
            revision.update { it + 1 }
            downloading.update { it - url }
        }
    }

    suspend fun refreshStale(now: Long = Clock.System.now().toEpochMilliseconds()): Boolean {
        val stale = withContext(Dispatchers.IO) {
            dao.observeAll().first().filter { record ->
                val installed = installed(record.source) ?: return@filter true
                now - installed.updatedAt >= REFRESH_AFTER.inWholeMilliseconds || !installed.kinds.containsAll(expectedKinds(record))
            }.map { it.source }
        }
        return coroutineScope { stale.map { async { download(it) } }.awaitAll() }.any { it.isSuccess }
    }

    suspend fun refreshManaged(
        lists: Collection<ManagedList>,
        now: Long = Clock.System.now().toEpochMilliseconds(),
        onTransfer: (Transfer) -> Unit = {}
    ): Boolean {
        val stale = withContext(Dispatchers.IO) {
            lists.filter { list ->
                val installed = installed(list.url)
                installed == null || list.kind !in installed.kinds || now - installed.updatedAt >= REFRESH_AFTER.inWholeMilliseconds
            }
        }
        val transfers = Transfers(stale.size, onTransfer)
        val refreshed = coroutineScope {
            stale.mapIndexed { index, list ->
                async {
                    flights.run(list.url, transfers.part(index)) { report -> fetchManaged(list, report) }.isSuccess
                        .also { transfers.finish(index) }
                }
            }.awaitAll()
        }
        if (stale.isNotEmpty()) revision.update { it + 1 }
        return refreshed.any { it }
    }

    suspend fun downloadManaged(list: ManagedList, onTransfer: (Transfer) -> Unit = {}): Result<Unit> =
        flights.run(list.url, onTransfer) { report -> fetchManaged(list, report) }.also { revision.update { it + 1 } }

    fun installedAmong(lists: Collection<ManagedList>): Flow<Set<ManagedList>> =
        revision.map { lists.filterTo(HashSet()) { list -> installed(list.url)?.kinds?.contains(list.kind) == true } }.flowOn(Dispatchers.IO)

    suspend fun rename(url: String, name: String?) = withContext(Dispatchers.IO) {
        dao.rename(url, name?.trim()?.takeIf { it.isNotEmpty() })
    }

    private suspend fun fetchManaged(list: ManagedList, report: (Transfer) -> Unit): Result<Unit> =
        try {
            withContext(Dispatchers.IO) { install(list.source, prune = false, report) }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }

    suspend fun delete(url: String) {
        deleteFiles(url)
        withContext(Dispatchers.IO) { dao.delete(url) }
    }

    suspend fun deleteFiles(url: String) {
        flights.awaitRunning(url)
        withContext(Dispatchers.IO) {
            RuleSetKind.entries.forEach { kind ->
                runCatching { store.remove(RuleLists.fileName(url, kind)) }
                forgetEntries(url, kind)
            }
            revision.update { it + 1 }
        }
    }

    private fun expectedKinds(record: RuleListEntity): Set<RuleSetKind> = setOfNotNull(RuleSetKind.fromBehavior(record.kind))

    private data class Installation(val title: String?, val entries: Long)

    private suspend fun install(source: RuleListSource, prune: Boolean, report: (Transfer) -> Unit): Installation {
        val url = source.url
        val key = RuleLists.key(url)
        val dir = FileDownload.directory(store.stagingDir())
        val staged = mutableListOf<Path>()
        try {
            var title: String? = null
            val raw = Path(dir, "$key$DOWNLOAD_SUFFIX").also(staged::add)
            fetch(url, raw, report)
            val sets = when (RuleListContent.of(raw)) {
                RuleListContent.MRS -> listOf(installSet(key, raw, RuleSetFormat.MRS, source.kind))
                RuleListContent.TEXT -> {
                    val parsed = SystemFileSystem.source(raw).buffered().use { input ->
                        RuleListParser.parse(generateSequence { input.readLine() })
                    }
                    title = parsed.title
                    val byKind = RuleSetKind.entries.filter { source.kind == null || it == source.kind }
                        .associateWith { kind -> parsed.entries(kind) }
                        .filterValues { it.isNotEmpty() }
                    if (byKind.isEmpty()) {
                        throw RuleListException(if (parsed.size > 0) RuleListFailure.WRONG_KIND else RuleListFailure.EMPTY)
                    }
                    byKind.map { (kind, entries) ->
                        val text = Path(dir, "$key.${kind.behavior}$TEXT_SUFFIX").also(staged::add)
                        SystemFileSystem.sink(text).buffered().use { out -> entries.forEach { out.writeString(it + "\n") } }
                        installSet(key, text, RuleSetFormat.TEXT, kind)
                    }
                }
                RuleListContent.OTHER -> throw RuleListException(RuleListFailure.NOT_A_LIST)
            }
            sets.forEach { rememberEntries(url, it) }
            if (prune) {
                val kinds = sets.mapTo(HashSet()) { it.kind }
                RuleSetKind.entries.filterNot { it in kinds }.forEach { kind ->
                    store.remove(RuleLists.fileName(url, kind))
                    forgetEntries(url, kind)
                }
            }
            return Installation(title, sets.sumOf { it.count })
        } finally {
            staged.forEach { runCatching { SystemFileSystem.delete(it, mustExist = false) } }
        }
    }

    private fun countFile(url: String, kind: RuleSetKind): Path = Path(store.stagingDir(), RuleLists.fileName(url, kind) + COUNT_SUFFIX)

    private fun rememberEntries(url: String, set: InstalledSet) {
        runCatching {
            SystemFileSystem.sink(countFile(url, set.kind)).buffered().use { it.writeString(set.count.toString()) }
        }
    }

    private fun forgetEntries(url: String, kind: RuleSetKind) {
        runCatching { SystemFileSystem.delete(countFile(url, kind), mustExist = false) }
    }

    private suspend fun installSet(key: String, file: Path, format: RuleSetFormat, kind: RuleSetKind?): InstalledSet =
        try {
            store.install(key, file, format, kind)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val failure = RuleListFailure.fromWire(error.message) ?: RuleListFailure.SAVE
            throw RuleListException(failure, error.message.takeIf { failure == RuleListFailure.SAVE })
        }

    private fun ParsedRuleList.entries(kind: RuleSetKind): List<String> = when (kind) {
        RuleSetKind.DOMAIN -> domains
        RuleSetKind.IPCIDR -> cidrs
    }

    private suspend fun fetch(url: String, target: Path, report: (Transfer) -> Unit) {
        FileDownload.save(route, url, target, MAX_BYTES, onTransfer = report)
    }

    companion object {
        const val MAX_BYTES = 32L shl 20
        val REFRESH_AFTER = 86_400_000.milliseconds
        private const val DOWNLOAD_SUFFIX = ".download"
        private const val TEXT_SUFFIX = ".txt"
        private const val COUNT_SUFFIX = ".count"
    }
}

internal enum class RuleListContent {
    MRS,
    TEXT,
    OTHER;

    companion object {
        private const val SNIFF_BYTES = 8 * 1024
        private val ZSTD = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte())
        private val BINARY_MAGIC = listOf(
            byteArrayOf(0x50, 0x4B, 0x03, 0x04),
            byteArrayOf(0x1F, 0x8B.toByte()),
            byteArrayOf(0x25, 0x50, 0x44, 0x46),
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        )
        private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

        fun of(file: Path): RuleListContent {
            val head = ByteArray(SNIFF_BYTES)
            val read = SystemFileSystem.source(file).buffered().use { it.readAtMostTo(head) }
            return of(head.copyOf(read.coerceAtLeast(0)))
        }

        fun of(head: ByteArray): RuleListContent = when {
            head.startsWith(ZSTD) -> MRS
            head.isEmpty() || BINARY_MAGIC.any { head.startsWith(it) } || head.any { it == 0.toByte() } -> OTHER
            head.dropBom().firstOrNull { !it.toInt().toChar().isWhitespace() } == '<'.code.toByte() -> OTHER
            else -> TEXT
        }

        private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
            size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

        private fun ByteArray.dropBom(): List<Byte> = if (startsWith(BOM)) drop(BOM.size) else toList()
    }
}
