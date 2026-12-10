package io.github.yulbax.erkin.vpn.core

import at.asitplus.cidre.IpAddress
import at.asitplus.cidre.IpNetwork

object PrivateNetworks {
    val CIDRS = listOf(
        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "100.64.0.0/10",
        "fc00::/7", "fe80::/10"
    )

    private val v4 = CIDRS.filterNot { ':' in it }.map { IpNetwork.V4(it) }
    private val v6 = CIDRS.filter { ':' in it }.map { IpNetwork.V6(it) }

    fun contains(host: String): Boolean = when (val address = literal(host.removeSurrounding("[", "]"))) {
        is IpAddress.V4 -> v4.any { address in it }
        is IpAddress.V6 -> v6.any { address in it }
        null -> false
    }

    private fun literal(host: String): IpAddress<*, *>? = runCatching { IpAddress(host.trim().lowercase()) }.getOrNull()
}
