package io.github.yulbax.erkin.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.yulbax.erkin.data.profile.ServerSort
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.DnsList
import io.github.yulbax.erkin.vpn.core.DnsTransport
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
@Entity(tableName = "settings")
data class SettingsEntity(
    @Transient @PrimaryKey val id: Int = 1,
    val byeDpiArgs: String = "",
    @Transient val tunStack: String = "gvisor",
    val mtu: Int = NetworkOptions.DEFAULT.mtu,
    val ipv6Mode: String = NetworkOptions.DEFAULT.ipv6Mode.wire,
    val dnsRemote: String = DnsList.encode(NetworkOptions.DEFAULT.dnsRemote),
    val dnsDirect: String = NetworkOptions.DEFAULT.serviceDns.stored(),
    val byeDpiDnsAddress: String = DnsList.encode(NetworkOptions.DEFAULT.byeDpiDns.addresses),
    val byeDpiDnsTransport: String = NetworkOptions.DEFAULT.byeDpiDns.transport.wire,
    val sniff: Boolean = NetworkOptions.DEFAULT.sniff,
    val bypassLan: Boolean = NetworkOptions.DEFAULT.bypassLan,
    val autoConnect: Boolean = false,
    val preferredFingerprint: String = NetworkOptions.DEFAULT.preferredFingerprint?.wire ?: "",
    val homeHintSeen: Boolean = false,
    val appsHintSeen: Boolean = false,
    val newAppsConnectionType: String = "",
    val rulesHintSeen: Boolean = false,
    val blockQuic: Boolean = NetworkOptions.DEFAULT.blockQuic,
    val chainsHintSeen: Boolean = false,
    val serverSort: String = ServerSort.DEFAULT.wire,
    val homeCardPosition: String = HomeCardPosition.DEFAULT.wire,
    val byeDpiSearchSni: String = "",
    val themeMode: String = ThemeMode.DEFAULT.wire,
    val missesToSwitch: Int = ServerProbePolicy.MISSES_TO_SWITCH,
    val balancerMode: String = BalancerMode.DEFAULT.wire,
    val palette: String = Palette.DEFAULT.wire
) {
    fun palette(): Palette = Palette.fromWire(palette) ?: Palette.DEFAULT

    fun balancerMode(): BalancerMode = BalancerMode.fromWire(balancerMode) ?: BalancerMode.DEFAULT

    fun missesBeforeSwitch(): Int = missesToSwitch.coerceIn(ServerProbePolicy.MISSES_TO_SWITCH_RANGE)

    fun themeMode(): ThemeMode = ThemeMode.fromWire(themeMode) ?: ThemeMode.DEFAULT

    fun homeCardPosition(): HomeCardPosition = HomeCardPosition.fromWire(homeCardPosition) ?: HomeCardPosition.DEFAULT

    fun serverSort(): ServerSort = ServerSort.fromWire(serverSort) ?: ServerSort.DEFAULT

    fun newAppsConnectionType(platformDefault: ConnectionType): ConnectionType =
        ConnectionType.fromWire(newAppsConnectionType)?.takeIf { it in ConnectionType.FOR_NEW_APPS } ?: platformDefault

    fun networkOptions(): NetworkOptions = NetworkOptions(
        mtu = mtu,
        ipv6Mode = Ipv6Mode.fromWire(ipv6Mode),
        dnsRemote = DnsList.restore(DnsList.decode(dnsRemote), RemoteDns.DEFAULT, RemoteDns::normalize),
        serviceDns = ServiceDns.fromStored(dnsDirect),
        byeDpiDns = ByeDpiDns(
            DnsList.restore(DnsList.decode(byeDpiDnsAddress), ByeDpiDns.DEFAULT.addresses, ByeDpiDns::normalizeAddress),
            DnsTransport.fromWire(byeDpiDnsTransport)
        ),
        sniff = sniff,
        bypassLan = bypassLan,
        blockQuic = blockQuic,
        preferredFingerprint = TlsFingerprint.fromWire(preferredFingerprint)
    )

    fun withNetworkOptions(options: NetworkOptions): SettingsEntity = copy(
        mtu = options.mtu,
        ipv6Mode = options.ipv6Mode.wire,
        dnsRemote = DnsList.encode(options.dnsRemote),
        dnsDirect = options.serviceDns.stored(),
        byeDpiDnsAddress = DnsList.encode(options.byeDpiDns.addresses),
        byeDpiDnsTransport = options.byeDpiDns.transport.wire,
        sniff = options.sniff,
        bypassLan = options.bypassLan,
        blockQuic = options.blockQuic,
        preferredFingerprint = options.preferredFingerprint?.wire ?: ""
    )
}

enum class HomeCardPosition(val wire: String) {
    TOP("top"),
    BOTTOM("bottom");

    companion object {
        val DEFAULT = TOP

        fun fromWire(wire: String): HomeCardPosition? = entries.firstOrNull { it.wire == wire }
    }
}

enum class Palette(val wire: String) {
    SYSTEM("system"),
    CATPPUCCIN("catppuccin"),
    TOKYO_NIGHT("tokyo-night"),
    NORD("nord"),
    GRUVBOX("gruvbox"),
    ROSE_PINE("rose-pine"),
    DRACULA("dracula"),
    NEON_SUNSET("neon-sunset");

    companion object {
        val DEFAULT = SYSTEM

        fun fromWire(wire: String): Palette? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ThemeMode(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        val DEFAULT = SYSTEM

        fun fromWire(wire: String): ThemeMode? = entries.firstOrNull { it.wire == wire }
    }
}
