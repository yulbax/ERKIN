package io.github.yulbax.erkin.proxy.protocol

import io.github.yulbax.erkin.proxy.LinkHandler
import io.github.yulbax.erkin.proxy.ParsedLink
import io.github.yulbax.erkin.proxy.ShareLink
import io.github.yulbax.erkin.vpn.core.EngineRequirement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class NaiveTransport(val scheme: String, val core: String) {
    HTTPS("naive+https", "https"),
    QUIC("naive+quic", "quic")
}

object Naive : LinkHandler {
    override val coreType = "naive"
    override val schemes: List<String> = NaiveTransport.entries.map { it.scheme }

    override fun parse(link: ShareLink): ParsedLink {
        val q = link.query
        val transport = NaiveTransport.entries.first { it.scheme == link.scheme }

        val descriptor = buildJsonObject {
            proxy(coreType, link.host, link.port ?: 443)
            link.user?.takeIf { it.isNotEmpty() }?.let { putCredentials(it, link.password.orEmpty()) }
            put("protocol", transport.core)
            q["sni"]?.takeIf { it.isNotEmpty() }?.let { put("sni", it) }
            q["insecure-concurrency"]?.toIntOrNull()?.let { put("insecure-concurrency", it) }
            q["extra-headers"]?.takeIf { it.isNotEmpty() }?.let { put("extra-headers", it) }
            put("udp", q.wantsUdpOverTcp())
            udpOverTcp(q)
        }
        return ParsedLink(link.title, descriptor)
    }

    override fun requirements(descriptor: JsonObject): Set<EngineRequirement> = emptySet()
}
