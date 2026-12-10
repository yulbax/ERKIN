package io.github.yulbax.erkin.vpn

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.ProxyConfig
import io.ktor.client.engine.curl.Curl
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol

private const val LOOPBACK = "127.0.0.1"

internal actual fun socksClient(endpoint: SocksEndpoint?, configure: HttpClientConfig<*>.() -> Unit): HttpClient =
    HttpClient(Curl) {
        engine { proxy = endpoint?.let(::socksProxy) }
        configure()
    }

internal actual fun Throwable.isNetworkFailure(): Boolean =
    this is ConnectTimeoutException || this is HttpRequestTimeoutException

private fun socksProxy(endpoint: SocksEndpoint): ProxyConfig = ProxyConfig(
    URLBuilder(
        protocol = URLProtocol.SOCKS,
        host = LOOPBACK,
        port = endpoint.port,
        user = endpoint.credentials?.username,
        password = endpoint.credentials?.password
    ).build()
)
