package io.github.yulbax.erkin.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.server.ServerEntity

data class App(
    val packageName: String,
    val name: String,
    val isSystemApp: Boolean,
    val connectionType: ConnectionType = ConnectionType.VPN,
    val path: String? = null,
    val serverId: Long? = null
) {
    val channel: Channel get() = Channel(connectionType, serverId)

    fun entry(): AppEntity = AppEntity(packageName, name, isSystemApp, path)
}

@Entity(tableName = "apps")
data class AppEntity(
    @PrimaryKey val packageName: String,
    val name: String,
    val isSystemApp: Boolean,
    val path: String? = null
)

@Entity(
    tableName = "app_routes",
    primaryKeys = ["profileId", "packageName"],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ServerEntity::class, parentColumns = ["id"], childColumns = ["serverId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("serverId")]
)
data class AppRouteEntity(
    val profileId: Long,
    val packageName: String,
    val connectionType: ConnectionType,
    val serverId: Long? = null
)

fun List<AppEntity>.withChannels(channels: Map<String, Channel>): List<App> = mapNotNull { known ->
    channels[known.packageName]?.let { App(known.packageName, known.name, known.isSystemApp, it.type, known.path, it.serverId) }
}

fun ConnectionType.carriesTraffic(hasServers: Boolean): Boolean =
    this == ConnectionType.BYEDPI || (this == ConnectionType.VPN && hasServers)

data class ChannelUse(val any: Boolean, val vpn: Boolean, val byeDpi: Boolean, val withoutServer: Boolean) {
    companion object {
        fun of(routed: RoutedApps, newApps: ConnectionType): ChannelUse = ChannelUse(
            any = !routed.isEmpty || newApps.carriesTraffic(hasServers = true),
            vpn = routed.hasVpn || newApps == ConnectionType.VPN,
            byeDpi = routed.hasByeDpi || newApps == ConnectionType.BYEDPI,
            withoutServer = routed.runsWithoutServer || newApps.carriesTraffic(hasServers = false)
        )
    }
}

fun isExecutablePath(id: String): Boolean = '/' in id || '\\' in id

fun executableName(id: String): String = id.substringAfterLast('/').substringAfterLast('\\')

enum class ConnectionType(val wire: String, val needsServer: Boolean = false) {
    BLOCK("BLOCK"), BYPASS("BYPASS"), DIRECT("DIRECT"), BYEDPI("BYEDPI"), VPN("VPN", needsServer = true);

    companion object {
        val FOR_NEW_APPS: List<ConnectionType> = listOf(BYPASS, DIRECT, BYEDPI, VPN)

        fun fromWire(value: String): ConnectionType? = entries.firstOrNull { it.wire == value }
    }
}

data class RoutedApps(
    val byeDpiPackages: List<String>,
    val vpnPackages: List<String>,
    val directPaths: List<String> = emptyList(),
    val directPackages: List<String> = emptyList(),
    val blockedPackages: List<String> = emptyList(),
    val bypassPackages: List<String> = emptyList()
) {
    val tunneledPackages: List<String> get() = blockedPackages + byeDpiPackages + vpnPackages + directPackages
    val hasByeDpi: Boolean get() = byeDpiPackages.isNotEmpty()
    val hasVpn: Boolean get() = vpnPackages.isNotEmpty()
    val hasBlocked: Boolean get() = blockedPackages.isNotEmpty()
    val hasDirect: Boolean get() = directPackages.isNotEmpty()
    val isEmpty: Boolean get() = !hasByeDpi && !hasVpn && !hasBlocked && !hasDirect
    val runsWithoutServer: Boolean get() = hasByeDpi || hasBlocked || hasDirect

    companion object {
        fun from(channels: Map<String, Channel>, hasServers: Boolean = true): RoutedApps {
            val vpn = channels.on(ConnectionType.VPN)
            val bypass = channels.on(ConnectionType.BYPASS) + if (hasServers) emptyList() else vpn
            val direct = channels.on(ConnectionType.DIRECT)
            return RoutedApps(
                byeDpiPackages = channels.on(ConnectionType.BYEDPI),
                vpnPackages = if (hasServers) vpn else emptyList(),
                directPaths = (direct + bypass).filter(::isExecutablePath),
                directPackages = direct.filterNot(::isExecutablePath),
                blockedPackages = channels.on(ConnectionType.BLOCK),
                bypassPackages = bypass
            )
        }

        private fun Map<String, Channel>.on(type: ConnectionType): List<String> = filterValues { it.type == type }.keys.toList()
    }
}
