package io.github.yulbax.erkin.vpn

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.Volatile
import kotlin.time.Duration

class DownloadRoute {
    @Volatile var tunnel: SocksEndpoint? = null

    suspend fun <T> fetch(
        url: String,
        timeout: Duration,
        followRedirects: Boolean = true,
        request: HttpRequestBuilder.() -> Unit = {},
        read: suspend (HttpResponse) -> T
    ): T {
        val endpoint = tunnel ?: return exchange(null, url, timeout, followRedirects, request, read)
        var answered = false
        return try {
            exchange(endpoint, url, timeout, followRedirects, request) { response ->
                answered = true
                read(response)
            }
        } catch (viaTunnel: Exception) {
            if (viaTunnel is CancellationException || (answered && !viaTunnel.isNetworkFailure())) throw viaTunnel
            try {
                exchange(null, url, timeout, followRedirects, request, read)
            } catch (direct: Exception) {
                if (direct !is CancellationException) direct.addSuppressed(viaTunnel)
                throw direct
            }
        }
    }
}
