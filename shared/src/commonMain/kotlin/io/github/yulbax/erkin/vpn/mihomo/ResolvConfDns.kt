package io.github.yulbax.erkin.vpn.mihomo

import at.asitplus.cidre.IpAddress
import at.asitplus.cidre.IpNetwork
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

object ResolvConfDns {
    private val RESOLV_CONF = Path("/etc/resolv.conf")
    private val RESOLVED_UPSTREAM = Path("/run/systemd/resolve/resolv.conf")
    private val LOOPBACK = listOf(IpNetwork("127.0.0.0/8"), IpNetwork("::1/128"))
    private val LINK_LOCAL = listOf(IpNetwork("169.254.0.0/16"), IpNetwork("fe80::/10"))
    private val WHITESPACE = Regex("\\s+")

    fun detect(read: (Path) -> String? = ::readText): SystemDns {
        val configured = nameservers(read(RESOLV_CONF))
        if (configured.isEmpty() || configured.any { !it.isLoopback }) return SystemDns.Local
        val upstream = nameservers(read(RESOLVED_UPSTREAM)).filterNot { it.isLoopback || it.isLinkLocal }
        if (upstream.isNotEmpty() && upstream.all { it.isOwnTun }) return SystemDns.Local
        return upstream.firstOrNull { !it.isOwnTun }?.let { SystemDns.Server(it.toString()) } ?: SystemDns.Unknown
    }

    private val IpAddress<*, *>.isLoopback: Boolean get() = LOOPBACK.any { it.contains(this) }

    private val IpAddress<*, *>.isLinkLocal: Boolean get() = LINK_LOCAL.any { it.contains(this) }

    private val IpAddress<*, *>.isOwnTun: Boolean get() = DesktopTun.networks.any { it.contains(this) }

    private fun IpNetwork<*, *>.contains(address: IpAddress<*, *>): Boolean = when {
        this is IpNetwork.V4 && address is IpAddress.V4 -> address in this
        this is IpNetwork.V6 && address is IpAddress.V6 -> address in this
        else -> false
    }

    private fun nameservers(text: String?): List<IpAddress<*, *>> =
        text.orEmpty().lineSequence()
            .map { it.trim().split(WHITESPACE) }
            .filter { it.size >= 2 && it[0] == "nameserver" }
            .mapNotNull { runCatching { IpAddress(it[1].substringBefore('%')) }.getOrNull() }
            .toList()

    private fun readText(path: Path): String? =
        runCatching { SystemFileSystem.source(path).buffered().use { it.readString() } }.getOrNull()
}
