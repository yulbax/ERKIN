package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.util.absoluteUrl
import io.github.yulbax.erkin.util.scheme

enum class Ipv6Mode(val wire: String) {
    DISABLE("disable"),
    ENABLE("enable");

    val ipv6Enabled: Boolean get() = this != DISABLE

    companion object {
        private val LEGACY_ENABLED = setOf("prefer", "only")

        fun fromWire(value: String?): Ipv6Mode =
            entries.firstOrNull { it.wire == value } ?: if (value in LEGACY_ENABLED) ENABLE else DISABLE

        fun isKnownWire(value: String): Boolean = entries.any { it.wire == value } || value in LEGACY_ENABLED
    }
}

enum class TlsFingerprint(val wire: String) {
    CHROME("chrome"),
    FIREFOX("firefox"),
    EDGE("edge"),
    SAFARI("safari"),
    IOS("ios"),
    ANDROID("android"),
    RANDOM("random"),
    RANDOMIZED("randomized");

    companion object {
        fun fromWire(value: String?): TlsFingerprint? =
            value?.let { v -> entries.firstOrNull { it.wire == v } }
    }
}

enum class DnsTransport(val wire: String) {
    TLS("tls"),
    UDP("udp");

    val encrypted: Boolean get() = this == TLS

    companion object {
        fun of(encrypted: Boolean): DnsTransport = if (encrypted) TLS else UDP

        fun fromWire(value: String?): DnsTransport = entries.firstOrNull { it.wire == value } ?: TLS

        fun isKnownWire(value: String): Boolean = entries.any { it.wire == value }
    }
}

object DnsList {
    const val MAX_SERVERS = 4
    private const val SEPARATOR = "\n"

    fun decode(stored: String): List<String> = stored.split(SEPARATOR).map(String::trim).filter(String::isNotEmpty)

    fun encode(servers: List<String>): String = servers.joinToString(SEPARATOR)

    fun normalize(servers: List<String>, server: (String) -> String?): List<String>? =
        servers.map { server(it) ?: return null }.distinct().takeIf { it.size in 1..MAX_SERVERS }

    fun restore(stored: List<String>, fallback: List<String>, server: (String) -> String?): List<String> =
        stored.mapNotNull(server).distinct().take(MAX_SERVERS).ifEmpty { fallback }

    fun isNormalized(stored: String, server: (String) -> String?): Boolean {
        val servers = decode(stored)
        return encode(servers) == stored && normalize(servers, server) == servers
    }
}

object IpLiteral {
    fun normalize(raw: String): String? {
        val input = raw.trim().lowercase().removeSurrounding("[", "]")
        if ('/' in input) return null
        return input.takeIf { RuleValues.Cidr.normalize(it) != null }
    }

    fun host(address: String): String = if (':' in address) "[$address]" else address
}

data class ServiceDns(val addresses: List<String>, val system: Boolean) {
    fun nameservers(): List<String> = addresses.map { address -> IpLiteral.normalize(address)?.let(IpLiteral::host) ?: address }

    fun stored(): String = DnsList.encode(listOfNotNull(SYSTEM.takeIf { system }) + addresses)

    companion object {
        val DEFAULT = ServiceDns(listOf("1.1.1.1"), system = true)
        private const val SYSTEM = "system"
        private val SCHEMES = setOf("udp", "tcp", "tls", "https", "quic")

        fun normalizeAddress(raw: String): String? {
            val input = raw.trim()
            if ("://" !in input) return IpLiteral.normalize(input)
            if ('#' in input) return null
            val url = absoluteUrl(input) ?: return null
            val scheme = url.scheme.takeIf { it in SCHEMES } ?: return null
            IpLiteral.normalize(url.host) ?: return null
            return scheme + input.substring(input.indexOf("://"))
        }

        fun fromStored(stored: String): ServiceDns {
            val entries = DnsList.decode(stored)
            if (entries.isEmpty()) return DEFAULT
            return ServiceDns(DnsList.restore(entries - SYSTEM, DEFAULT.addresses, ::normalizeAddress), SYSTEM in entries)
        }

        fun withSystem(stored: String): String = fromStored(stored).copy(system = true).stored()

        fun isValidStored(stored: String): Boolean {
            val entries = DnsList.decode(stored)
            val system = entries.firstOrNull() == SYSTEM
            val addresses = if (system) entries.drop(1) else entries
            return DnsList.encode(entries) == stored && DnsList.normalize(addresses, ::normalizeAddress) == addresses
        }
    }
}

data class ByeDpiDns(val addresses: List<String>, val transport: DnsTransport) {
    fun resolvers(): String = addresses.joinToString(" ") { "${transport.wire}://${IpLiteral.host(it)}" }

    companion object {
        val DEFAULT = ByeDpiDns(listOf("1.1.1.1"), DnsTransport.TLS)

        fun normalizeAddress(raw: String): String? = IpLiteral.normalize(raw)
    }
}
