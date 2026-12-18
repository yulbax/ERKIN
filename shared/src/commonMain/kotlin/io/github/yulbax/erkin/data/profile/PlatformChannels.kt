package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.data.ConnectionType

data class PlatformChannels(
    val newApps: ConnectionType,
    private val localAppsBypass: Boolean = false,
    val inherits: Boolean = false
) {
    fun channelOf(app: String, newApps: ConnectionType): ConnectionType =
        if (localAppsBypass && newApps == ConnectionType.VPN && isLocal(app)) ConnectionType.BYPASS else newApps

    fun leftUntouched(profile: Profile): Boolean =
        profile.newApps == newApps && profile.channels.all { (app, channel) -> !inherits && channel == Channel(channelOf(app, newApps)) }

    fun imported(channels: Map<String, Channel>, newApps: ConnectionType, explicit: Boolean): Map<String, Channel> =
        if (!inherits || explicit) channels else channels.filterValues { it.isOwn(newApps, inherits = false) }

    private fun isLocal(app: String): Boolean = app.split('.').any { it.lowercase() in LOCAL_SEGMENTS }

    private companion object {
        val LOCAL_SEGMENTS = setOf("ru", "yandex", "vkontakte", "vk")
    }
}
