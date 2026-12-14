package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.data.ConnectionType

data class PlatformChannels(val newApps: ConnectionType, private val localAppsBypass: Boolean = false) {
    fun channelOf(app: String, newApps: ConnectionType): ConnectionType =
        if (localAppsBypass && newApps == ConnectionType.VPN && isLocal(app)) ConnectionType.BYPASS else newApps

    fun leftUntouched(profile: Profile): Boolean =
        profile.newApps == newApps && profile.channels.all { (app, channel) -> channel == Channel(channelOf(app, newApps)) }

    private fun isLocal(app: String): Boolean = app.split('.').any { it.lowercase() in LOCAL_SEGMENTS }

    private companion object {
        val LOCAL_SEGMENTS = setOf("ru", "yandex", "vkontakte", "vk")
    }
}
