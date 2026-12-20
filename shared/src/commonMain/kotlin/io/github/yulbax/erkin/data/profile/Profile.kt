package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import kotlin.jvm.JvmInline

@JvmInline
value class ProfileId(val value: Long)

sealed interface MainRoute {
    data object None : MainRoute

    data class Server(val id: Long) : MainRoute

    data class WholeGroup(val groupId: Long) : MainRoute
}

data class Channel(val type: ConnectionType, val serverId: Long? = null) {
    val boundServerId: Long? get() = serverId.takeIf { type == ConnectionType.VPN }

    fun isOwn(newApps: ConnectionType, inherits: Boolean): Boolean =
        inherits || type != newApps || boundServerId != null
}

data class Profile(
    val id: ProfileId,
    val uid: String,
    val name: String,
    val active: Boolean,
    val main: MainRoute,
    val newApps: ConnectionType,
    val channels: Map<String, Channel>,
    val rules: List<RoutingRuleEntity>,
    val byeDpiArgs: String,
    val network: NetworkOptions,
    val inherits: Boolean = false
) {
    val ownChannels: Map<String, Channel> get() = channels.filterValues(::isOwn)

    fun isOwn(channel: Channel): Boolean = channel.isOwn(newApps, inherits)

    fun isUntouched(platform: PlatformChannels): Boolean =
        name.isEmpty() && rules.isEmpty() && byeDpiArgs.isBlank() && network == NetworkOptions.DEFAULT && platform.leftUntouched(this)

    fun holdsTheSameAs(other: Profile): Boolean =
        name == other.name && (other.main == MainRoute.None || main == other.main) && newApps == other.newApps && ownChannels == other.ownChannels &&
            rules.mapNotNull { it.toRule() } == other.rules.mapNotNull { it.toRule() } &&
            byeDpiArgs.trim() == other.byeDpiArgs.trim() && network == other.network

    companion object {
        const val MAX_NAME_LENGTH = 64

        fun normalizedName(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_NAME_LENGTH }
    }
}
