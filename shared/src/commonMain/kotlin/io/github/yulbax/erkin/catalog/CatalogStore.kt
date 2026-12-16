package io.github.yulbax.erkin.catalog

import io.github.yulbax.erkin.rulelist.Downloaded
import io.github.yulbax.erkin.rulelist.FileDownload
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.DownloadRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import org.kotlincrypto.hash.sha2.SHA256

enum class CatalogRefresh { CHANGED, UNCHANGED, FAILED }

class CatalogStore(
    private val directory: Path,
    private val route: DownloadRoute,
    private val log: AppLog,
    builtIn: String = BUILT_IN_CATALOG,
    private val url: String = URL,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {
    private val builtInCatalog = CatalogCodec.decode(builtIn) ?: Catalog()
    private val snapshot = SHA256().digest(builtIn.encodeToByteArray()).copyOf(SNAPSHOT_BYTES).toHexString()
    private val file = Path(directory, FILE)
    private val metaFile = Path(directory, META_FILE)
    private val staged = Path(directory, "$FILE$PART_SUFFIX")
    private val refreshing = Mutex()
    private val state = MutableStateFlow(stored()?.takeUnless(::isOlderThanBuiltIn) ?: builtInCatalog)

    val catalog: StateFlow<Catalog> = state.asStateFlow()

    suspend fun refreshIfDue(): Boolean = refresh(force = false) == CatalogRefresh.CHANGED

    suspend fun refreshNow(): CatalogRefresh = refresh(force = true)

    private suspend fun refresh(force: Boolean): CatalogRefresh = refreshing.withLock {
        withContext(Dispatchers.IO) {
            val meta = meta()?.takeIf { it.snapshot == snapshot && SystemFileSystem.exists(file) }
            if (!force && meta != null && nowMs() - meta.checkedAt < REFRESH_AFTER.inWholeMilliseconds) return@withContext CatalogRefresh.UNCHANGED
            try {
                download(meta)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                log.w(TAG, "catalog download failed: ${error.message ?: error::class.simpleName}")
                CatalogRefresh.FAILED
            }
        }
    }

    private suspend fun download(meta: CatalogMeta?): CatalogRefresh {
        SystemFileSystem.createDirectories(directory)
        return when (val result = FileDownload.save(route, url, staged, CatalogCodec.MAX_BYTES, meta?.etag)) {
            Downloaded.Unchanged -> {
                write(metaFile, json.encodeToString(CatalogMeta.serializer(), CatalogMeta(snapshot, meta?.etag, nowMs())))
                CatalogRefresh.UNCHANGED
            }
            is Downloaded.Saved -> {
                val parsed = CatalogCodec.decode(read(staged))
                if (parsed == null) {
                    SystemFileSystem.delete(staged, mustExist = false)
                    log.w(TAG, "downloaded catalog could not be read, keeping the current one")
                    return CatalogRefresh.FAILED
                }
                SystemFileSystem.atomicMove(staged, file)
                write(metaFile, json.encodeToString(CatalogMeta.serializer(), CatalogMeta(snapshot, result.etag, nowMs())))
                if (isOlderThanBuiltIn(parsed)) {
                    log.w(TAG, "downloaded catalog revision ${parsed.revision} is older than the built-in ${builtInCatalog.revision}, keeping the current one")
                    return CatalogRefresh.UNCHANGED
                }
                val changed = parsed != state.value
                state.value = parsed
                if (changed) log.i(TAG, "catalog updated: ${parsed.ruleSets.size} rule sets, ${parsed.siteLists.size} site lists")
                if (changed) CatalogRefresh.CHANGED else CatalogRefresh.UNCHANGED
            }
        }
    }

    private fun stored(): Catalog? = runCatching {
        meta()?.takeIf { it.snapshot == snapshot }?.let { CatalogCodec.decode(read(file)) }
    }.getOrNull()

    private fun isOlderThanBuiltIn(catalog: Catalog): Boolean = catalog.revision < builtInCatalog.revision

    private fun meta(): CatalogMeta? = runCatching { json.decodeFromString(CatalogMeta.serializer(), read(metaFile)) }.getOrNull()

    private fun read(path: Path): String = SystemFileSystem.source(path).buffered().use { it.readString() }

    private fun write(path: Path, text: String) {
        SystemFileSystem.sink(path).buffered().use { it.writeString(text) }
    }

    @Serializable
    private data class CatalogMeta(val snapshot: String, val etag: String? = null, val checkedAt: Long = 0)

    companion object {
        const val DIRECTORY = "catalog"
        const val URL = "https://raw.githubusercontent.com/yulbax/ERKIN-rules/release/catalog.json"
        private const val FILE = "catalog.json"
        private const val META_FILE = "catalog.meta.json"
        private const val PART_SUFFIX = ".part"
        private const val SNAPSHOT_BYTES = 8
        private const val TAG = "Catalog"
        private val REFRESH_AFTER = 1.days
        private val json = Json { ignoreUnknownKeys = true }
    }
}
