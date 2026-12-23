package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.vpn.mihomo.SystemDns
import java.net.Inet4Address
import java.net.InetAddress

object MacSystemDns : SystemDnsSource {
    private const val SCOPED_RESOLVERS = "DNS configuration (for scoped queries)"
    private val NAMESERVER = Regex("""nameserver\[\d+]\s*:\s*([0-9.]+)""")

    override fun detect(): SystemDns = fromScutil(scutilDns())

    fun fromScutil(output: String): SystemDns =
        output.lineSequence()
            .map(String::trim)
            .takeWhile { it != SCOPED_RESOLVERS }
            .mapNotNull { NAMESERVER.matchEntire(it)?.groupValues?.get(1) }
            .map(InetAddress::getByName)
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.let { SystemDns.Server(it.hostAddress) }
            ?: SystemDns.Unknown

    private fun scutilDns(): String = runCatching {
        ProcessBuilder("scutil", "--dns").redirectErrorStream(true).start().inputStream.bufferedReader().use { it.readText() }
    }.getOrDefault("")
}
