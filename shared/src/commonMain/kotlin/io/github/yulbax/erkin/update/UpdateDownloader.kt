package io.github.yulbax.erkin.update

import io.github.yulbax.erkin.vpn.DownloadRoute
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import org.kotlincrypto.hash.sha2.SHA256
import kotlin.time.Duration.Companion.milliseconds

class UpdateDownloader(private val route: DownloadRoute = DownloadRoute()) {
    suspend fun download(asset: ReleaseAsset, dir: Path, onProgress: (Float?) -> Unit): Path =
        withContext(Dispatchers.IO) {
            if (SystemFileSystem.exists(dir)) SystemFileSystem.list(dir).forEach { SystemFileSystem.delete(it) }
            SystemFileSystem.createDirectories(dir)
            val target = Path(dir, asset.name)
            val partial = Path(dir, asset.name + PARTIAL_SUFFIX)
            val actual = route.fetch(asset.url, TIMEOUT) { response ->
                val digest = SHA256()
                val code = response.status.value
                if (code !in 200..299) throw IOException("HTTP $code")
                val total = response.contentLength()?.takeIf { it > 0 } ?: asset.size.takeIf { it > 0 }
                val input = response.bodyAsChannel()
                SystemFileSystem.sink(partial).buffered().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.readAvailable(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        onProgress(total?.let { (done.toFloat() / it).coerceIn(0f, 1f) })
                    }
                }
                digest.digest().toHexString()
            }
            if (asset.sha256 != null && !asset.sha256.equals(actual, ignoreCase = true)) {
                SystemFileSystem.delete(partial)
                throw IOException("Checksum mismatch for ${asset.name}")
            }
            SystemFileSystem.atomicMove(partial, target)
            target
        }

    private companion object {
        val TIMEOUT = 30_000.milliseconds
        const val BUFFER_SIZE = 64 * 1024
        const val PARTIAL_SUFFIX = ".part"
    }
}
