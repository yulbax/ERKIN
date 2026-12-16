package io.github.yulbax.erkin.rulelist

import io.github.yulbax.erkin.vpn.DownloadRoute
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

sealed interface Downloaded {
    data object Unchanged : Downloaded

    data class Saved(val etag: String?) : Downloaded
}

object FileDownload {
    val TIMEOUT: Duration = 30.seconds
    private const val BUFFER_SIZE = 64 * 1024
    private const val HTML_TYPE = "text/html"
    private const val IDENTITY = "identity"

    fun directory(path: Path): Path {
        try {
            SystemFileSystem.createDirectories(path)
        } catch (error: IOException) {
            if (SystemFileSystem.metadataOrNull(path)?.isDirectory != true) throw error
        }
        return path
    }

    suspend fun save(
        route: DownloadRoute,
        url: String,
        target: Path,
        maxBytes: Long,
        etag: String? = null,
        onTransfer: (Transfer) -> Unit = {}
    ): Downloaded {
        val context = currentCoroutineContext()
        try {
            return route.fetch(url, TIMEOUT, request = {
                header(HttpHeaders.AcceptEncoding, IDENTITY)
                etag?.let { header(HttpHeaders.IfNoneMatch, it) }
            }) { response ->
                if (etag != null && response.status == HttpStatusCode.NotModified) return@fetch Downloaded.Unchanged
                val code = response.status.value
                if (code !in 200..299) throw RuleListException(RuleListFailure.DOWNLOAD, "HTTP $code")
                if (response.headers[HttpHeaders.ContentType].orEmpty().startsWith(HTML_TYPE)) throw RuleListException(RuleListFailure.NOT_A_LIST)
                val total = response.contentLength()?.takeIf { it > 0 }
                if ((total ?: 0) > maxBytes) throw RuleListException(RuleListFailure.TOO_LARGE)
                onTransfer(Transfer(0, total))
                val input = response.bodyAsChannel()
                SystemFileSystem.sink(target).buffered().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var done = 0L
                    while (true) {
                        context.ensureActive()
                        val read = input.readAvailable(buffer)
                        if (read < 0) break
                        done += read
                        if (done > maxBytes) throw RuleListException(RuleListFailure.TOO_LARGE)
                        output.write(buffer, 0, read)
                        onTransfer(Transfer(done, total))
                    }
                }
                Downloaded.Saved(response.headers[HttpHeaders.ETag])
            }
        } catch (error: RuleListException) {
            throw error
        } catch (error: IOException) {
            throw RuleListException(RuleListFailure.DOWNLOAD, error.message ?: error::class.simpleName)
        }
    }
}
