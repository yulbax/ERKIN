package io.github.yulbax.erkin.rulelist

import io.github.yulbax.erkin.data.profile.ManagedList
import io.github.yulbax.erkin.data.rules.RuleListDao
import io.github.yulbax.erkin.data.rules.RuleListEntity
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleSetFormat
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readLine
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
)

class RuleListDatabase(
    private val store: RuleListStore,
    private val dao: RuleListDao,
    private val route: DownloadRoute = DownloadRoute(),
    private val parts: (RuleListSource) -> List<RuleListSource> = RuleLists::parts
) {
    private val mutex = Mutex()
    private val downloading = MutableStateFlow(emptySet<String>())
    private val revision = MutableStateFlow(0)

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

    suspend fun add(source: RuleListSource, name: String? = null): Result<Unit> {
        withContext(Dispatchers.IO) {
            dao.insertIfAbsent(RuleListEntity(source = source.url, name = name, kind = source.kind?.behavior))
        }
        return download(source.url)
    }

    suspend fun download(url: String): Result<Unit> {
        downloading.update { it + url }
        return try {
            mutex.withLock {
                withContext(Dispatchers.IO) {
                    val record = dao.get(url) ?: RuleListEntity(url)
                    val installation = install(RuleListSource(url, RuleSetKind.fromBehavior(record.kind)), parts, prune = true)
                    dao.upsert(record.copy(title = installation.title, entries = installation.entries, failure = null, failureDetail = null))
                }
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

    suspend fun refreshStale(now: Long = System.currentTimeMillis()): Boolean {
        val stale = withContext(Dispatchers.IO) {
            dao.observeAll().first().filter { record ->
                val installed = installed(record.source) ?: return@filter true
                now - installed.updatedAt >= REFRESH_AFTER.inWholeMilliseconds || !installed.kinds.containsAll(expectedKinds(record))
            }.map { it.source }
        }
        return stale.map { download(it) }.any { it.isSuccess }
    }

    suspend fun refreshManaged(lists: Collection<ManagedList>, now: Long = System.currentTimeMillis()): Boolean {
        val stale = withContext(Dispatchers.IO) {
            lists.filter { list ->
                val installed = installed(list.url)
                installed == null || list.kind !in installed.kinds || now - installed.updatedAt >= REFRESH_AFTER.inWholeMilliseconds
            }
        }
        val refreshed = stale.map { list ->
            try {
                mutex.withLock { withContext(Dispatchers.IO) { install(list.source, { listOf(it) }, prune = false) } }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
        if (stale.isNotEmpty()) revision.update { it + 1 }
        return refreshed.any { it }
    }

    fun installedAmong(lists: Collection<ManagedList>): Flow<Set<ManagedList>> =
        revision.map { lists.filterTo(HashSet()) { list -> installed(list.url)?.kinds?.contains(list.kind) == true } }.flowOn(Dispatchers.IO)

    suspend fun rename(url: String, name: String?) = withContext(Dispatchers.IO) {
        dao.rename(url, name?.trim()?.takeIf { it.isNotEmpty() })
    }

    suspend fun delete(url: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            RuleSetKind.entries.forEach { runCatching { store.remove(RuleLists.fileName(url, it)) } }
            dao.delete(url)
            revision.update { it + 1 }
        }
    }

    private fun expectedKinds(record: RuleListEntity): Set<RuleSetKind> =
        parts(RuleListSource(record.source, RuleSetKind.fromBehavior(record.kind))).mapNotNullTo(HashSet()) { it.kind }

    private data class Installation(val title: String?, val entries: Long)

    private suspend fun install(source: RuleListSource, split: (RuleListSource) -> List<RuleListSource>, prune: Boolean): Installation {
        val url = source.url
        val key = RuleLists.key(url)
        val dir = store.stagingDir().also(SystemFileSystem::createDirectories)
        val staged = mutableListOf<Path>()
        try {
            var title: String? = null
            val sets = split(source).withIndex().flatMap { (index, part) ->
                val raw = Path(dir, "$key.$index$DOWNLOAD_SUFFIX").also(staged::add)
                fetch(part.url, raw)
                when (RuleListContent.of(raw)) {
                    RuleListContent.MRS -> listOf(installSet(key, raw, RuleSetFormat.MRS, part.kind))
                    RuleListContent.TEXT -> {
                        val parsed = SystemFileSystem.source(raw).buffered().use { input ->
                            RuleListParser.parse(generateSequence { input.readLine() })
                        }
                        title = parsed.title ?: title
                        val byKind = RuleSetKind.entries.filter { part.kind == null || it == part.kind }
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
            }
            if (prune) {
                val kinds = sets.mapTo(HashSet()) { it.kind }
                RuleSetKind.entries.filterNot { it in kinds }.forEach { store.remove(RuleLists.fileName(url, it)) }
            }
            return Installation(title, sets.sumOf { it.count })
        } finally {
            staged.forEach { runCatching { SystemFileSystem.delete(it, mustExist = false) } }
        }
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

    private suspend fun fetch(url: String, target: Path) {
        val context = currentCoroutineContext()
        try {
            route.fetch(url) { connection ->
                connection.connectTimeout = TIMEOUT.inWholeMilliseconds.toInt()
                connection.readTimeout = TIMEOUT.inWholeMilliseconds.toInt()
                try {
                    val code = connection.responseCode
                    if (code !in 200..299) throw RuleListException(RuleListFailure.DOWNLOAD, "HTTP $code")
                    if (connection.contentType.orEmpty().startsWith(HTML_TYPE)) throw RuleListException(RuleListFailure.NOT_A_LIST)
                    if (connection.contentLengthLong > MAX_BYTES) throw RuleListException(RuleListFailure.TOO_LARGE)
                    connection.inputStream.asSource().buffered().use { input ->
                        SystemFileSystem.sink(target).buffered().use { output ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            var done = 0L
                            while (true) {
                                context.ensureActive()
                                val read = input.readAtMostTo(buffer)
                                if (read < 0) break
                                done += read
                                if (done > MAX_BYTES) throw RuleListException(RuleListFailure.TOO_LARGE)
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            }
        } catch (error: RuleListException) {
            throw error
        } catch (error: IOException) {
            throw RuleListException(RuleListFailure.DOWNLOAD, error.message ?: error::class.simpleName)
        }
    }

    companion object {
        const val MAX_BYTES = 32L shl 20
        val REFRESH_AFTER = 86_400_000.milliseconds
        private val TIMEOUT = 30_000.milliseconds
        private const val BUFFER_SIZE = 64 * 1024
        private const val HTML_TYPE = "text/html"
        private const val DOWNLOAD_SUFFIX = ".download"
        private const val TEXT_SUFFIX = ".txt"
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
