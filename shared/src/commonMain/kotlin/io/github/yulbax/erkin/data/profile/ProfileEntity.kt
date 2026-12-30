package io.github.yulbax.erkin.data.profile

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.yulbax.erkin.data.AppRouteEntity
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.StoredRule
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.DnsList
import io.github.yulbax.erkin.vpn.core.DnsTransport
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable

@Serializable
data class ProfileSettings(
    val newAppsConnectionType: String = "",
    val byeDpiArgs: String = "",
    val mtu: Int = NetworkOptions.DEFAULT.mtu,
    val ipv6Mode: String = NetworkOptions.DEFAULT.ipv6Mode.wire,
    val dnsRemote: String = DnsList.encode(NetworkOptions.DEFAULT.dnsRemote),
    val dnsDirect: String = NetworkOptions.DEFAULT.serviceDns.stored(),
    val byeDpiDnsAddress: String = DnsList.encode(NetworkOptions.DEFAULT.byeDpiDns.addresses),
    val byeDpiDnsTransport: String = NetworkOptions.DEFAULT.byeDpiDns.transport.wire,
    val sniff: Boolean = NetworkOptions.DEFAULT.sniff,
    val bypassLan: Boolean = NetworkOptions.DEFAULT.bypassLan,
    val blockQuic: Boolean = NetworkOptions.DEFAULT.blockQuic,
    val preferredFingerprint: String = NetworkOptions.DEFAULT.preferredFingerprint?.wire ?: ""
) {
    fun newApps(platformDefault: ConnectionType): ConnectionType =
        ConnectionType.fromWire(newAppsConnectionType)?.takeIf { it in ConnectionType.FOR_NEW_APPS } ?: platformDefault

    fun network(): NetworkOptions = NetworkOptions(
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

    fun withNetwork(options: NetworkOptions): ProfileSettings = copy(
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

    companion object {
        fun of(profile: Profile): ProfileSettings =
            ProfileSettings(newAppsConnectionType = profile.newApps.wire, byeDpiArgs = profile.byeDpiArgs).withNetwork(profile.network)
    }
}

@Entity(
    tableName = "profiles",
    foreignKeys = [
        ForeignKey(entity = ServerEntity::class, parentColumns = ["id"], childColumns = ["mainServerId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = ServerGroupEntity::class, parentColumns = ["id"], childColumns = ["mainGroupId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("uid", unique = true), Index("mainServerId"), Index("mainGroupId")]
)
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val name: String = "",
    val position: Int = 0,
    val active: Boolean = false,
    val mainServerId: Long? = null,
    val mainGroupId: Long? = null,
    @Embedded val settings: ProfileSettings = ProfileSettings()
) {
    val main: MainRoute
        get() = mainGroupId?.let(MainRoute::WholeGroup) ?: mainServerId?.let(MainRoute::Server) ?: MainRoute.None

    companion object {
        fun newUid(): String = Uuid.random().toHexString()
    }
}

data class StoredProfile(
    @Embedded val row: ProfileEntity,
    @Relation(parentColumn = "id", entityColumn = "profileId") val routes: List<AppRouteEntity>,
    @Relation(entity = RoutingRuleEntity::class, parentColumn = "id", entityColumn = "profileId") val rules: List<StoredRule>
) {
    fun toProfile(platform: PlatformChannels) = Profile(
        id = ProfileId(row.id),
        uid = row.uid,
        name = row.name,
        active = row.active,
        main = row.main,
        newApps = row.settings.newApps(platform.newApps),
        channels = routes.sortedBy { it.packageName }.associate { it.packageName to Channel(it.connectionType, it.serverId) },
        rules = rules.sortedWith(compareBy({ it.row.position }, { it.row.id })).mapNotNull { it.toSaved() },
        byeDpiArgs = row.settings.byeDpiArgs,
        network = row.settings.network(),
        inherits = platform.inherits
    )
}
