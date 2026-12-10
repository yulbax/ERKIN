package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.util.absoluteUrl
import io.github.yulbax.erkin.util.scheme

object RemoteDns {
    private val SCHEMES = setOf("tls", "https", "quic", "udp", "tcp")
    private const val DEFAULT_SCHEME = "tls"
    private const val PRIVATE_SCHEME = "udp"
    private const val MAX_LENGTH = 255

    fun nameserver(value: String): String? {
        val input = value.trim()
        if (input.isEmpty() || input.length > MAX_LENGTH || input.any { it.isWhitespace() || it == '#' }) return null
        val url = if ("://" in input) input else "${defaultScheme(input)}://${if (':' in input && '[' !in input) "[$input]" else input}"
        val parsed = absoluteUrl(url) ?: return null
        if (parsed.scheme !in SCHEMES || parsed.host.isEmpty()) return null
        return url
    }

    val DEFAULT = listOf("1.1.1.1")

    fun isValid(value: String): Boolean = nameserver(value) != null

    fun normalize(value: String): String? = value.trim().takeIf(::isValid)

    private fun defaultScheme(host: String): String =
        if (PrivateNetworks.contains(host)) PRIVATE_SCHEME else DEFAULT_SCHEME
}
