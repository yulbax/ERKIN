package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.vpn.core.VpnEngine
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import kotlin.time.Duration.Companion.milliseconds

class SocksHealthProbe(byeDpiProbeUrl: String) : ChannelProbe {
    private val byeDpiCandidates = listOf(byeDpiProbeUrl) + ByeDpiSites.HEALTH_CHECK.map { "https://$it" }
    private var lastGoodByeDpi = 0

    override suspend fun byeDpiReachable(port: Int): Boolean {
        repeat(BYEDPI_ATTEMPTS) { attempt ->
            val index = (lastGoodByeDpi + attempt) % byeDpiCandidates.size
            if (SocksHttp.request(port, byeDpiCandidates[index], HttpMethod.Head, BYEDPI_TIMEOUT, null) { it.status } != null) {
                lastGoodByeDpi = index
                return true
            }
        }
        lastGoodByeDpi = (lastGoodByeDpi + BYEDPI_ATTEMPTS) % byeDpiCandidates.size
        return false
    }

    override suspend fun country(engine: VpnEngine): ExitCountry.Known? =
        ExitSource.entries.firstNotNullOfOrNull { source ->
            SocksHttp.request(
                engine.probeSocksPort, source.url, HttpMethod.Get, GEO_TIMEOUT,
                SocksCredentials(engine.probeUsername, engine.probePassword), source.referer
            ) { source.read(it.bodyAsText()) }
        }

    private companion object {
        val GEO_TIMEOUT = 6_000.milliseconds
        val BYEDPI_TIMEOUT = 4_000.milliseconds
        const val BYEDPI_ATTEMPTS = 3
    }
}
