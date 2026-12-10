package io.github.yulbax.erkin.vpn

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.android.Android
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.io.EOFException
import java.net.Authenticator
import java.net.PasswordAuthentication
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

private const val LOOPBACK = "127.0.0.1"

internal actual fun socksClient(endpoint: SocksEndpoint?, configure: HttpClientConfig<*>.() -> Unit): HttpClient {
    endpoint?.credentials?.let { SocksAuth.register(endpoint.port, it) }
    return HttpClient(Android) {
        engine { proxy = endpoint?.let { ProxyBuilder.socks(LOOPBACK, it.port) } }
        configure()
    }
}

internal actual fun Throwable.isNetworkFailure(): Boolean =
    this is SocketException || this is SocketTimeoutException || this is UnknownHostException ||
        this is SSLException || this is EOFException || this is ConnectTimeoutException || this is HttpRequestTimeoutException

private object SocksAuth : Authenticator() {
    private const val SOCKS = "SOCKS"
    private val credentials = ConcurrentHashMap<Int, PasswordAuthentication>()

    @Volatile private var installed = false

    fun register(port: Int, value: SocksCredentials) {
        credentials[port] = PasswordAuthentication(value.username, value.password.toCharArray())
        if (!installed) {
            synchronized(this) {
                if (!installed) {
                    setDefault(this)
                    installed = true
                }
            }
        }
    }

    override fun getPasswordAuthentication(): PasswordAuthentication? =
        credentials[requestingPort]?.takeIf { requestingProtocol.orEmpty().startsWith(SOCKS, ignoreCase = true) }
}
