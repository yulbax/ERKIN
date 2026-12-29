package io.github.yulbax.erkin.vpn

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration

data class SocksCredentials(val username: String, val password: String)

data class SocksEndpoint(val port: Int, val credentials: SocksCredentials?)

internal expect fun socksClient(endpoint: SocksEndpoint?, configure: HttpClientConfig<*>.() -> Unit): HttpClient

internal expect fun Throwable.isNetworkFailure(): Boolean

internal suspend fun <T> exchange(
    endpoint: SocksEndpoint?,
    url: String,
    timeout: Duration,
    followRedirects: Boolean,
    request: HttpRequestBuilder.() -> Unit,
    read: suspend (HttpResponse) -> T
): T = socksClient(endpoint) {
    this.followRedirects = followRedirects
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = timeout.inWholeMilliseconds
        socketTimeoutMillis = timeout.inWholeMilliseconds
    }
}.use { client -> client.prepareRequest(url, request).execute { read(it) } }

object SocksHttp {
    suspend fun <T> request(
        socksPort: Int,
        url: String,
        method: HttpMethod,
        timeout: Duration,
        credentials: SocksCredentials? = null,
        referer: String? = null,
        read: suspend (HttpResponse) -> T
    ): T? = try {
        withTimeoutOrNull(timeout) {
            exchange(SocksEndpoint(socksPort, credentials), url, timeout, followRedirects = false, request = {
                this.method = method
                header(HttpHeaders.Connection, "close")
                referer?.let { header(HttpHeaders.Referrer, it) }
            }, read = read)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
