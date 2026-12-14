package io.github.yulbax.erkin.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.PlatformChannels

class NewAppsChannelTest {
    private val database = testDatabase(appsCanBypass = false)
    private val profiles = testProfiles(database, PlatformChannels(ConnectionType.VPN))
    private val known = listOf(
        InstalledApp("/usr/bin/ghostty", "Ghostty", isSystemApp = false, isLaunchable = true, path = "/usr/bin/ghostty"),
        InstalledApp("/usr/bin/zen-bin", "Zen", isSystemApp = false, isLaunchable = true, path = "/usr/bin/zen-bin")
    )

    @After
    fun close() = database.close()

    @Test
    fun knownProgramsKeepTheChannelTheyShowedAndOnlyNewOnesTakeTheNewChannel() = runBlocking {
        val profile = profiles.active().id
        profiles.setChannels(profile, listOf(App("/usr/bin/zen-bin", "Zen", isSystemApp = false, ConnectionType.BYEDPI, path = "/usr/bin/zen-bin")))

        profiles.setNewApps(profile, ConnectionType.DIRECT, known)

        val saved = profiles.active()
        assertEquals(mapOf("/usr/bin/ghostty" to Channel(ConnectionType.VPN), "/usr/bin/zen-bin" to Channel(ConnectionType.BYEDPI)), saved.channels)
        assertEquals(ConnectionType.DIRECT, saved.newApps)
    }

    @Test
    fun choosingTheSameChannelPinsNothing() = runBlocking {
        profiles.setNewApps(profiles.active().id, ConnectionType.VPN, known)

        assertEquals(emptyMap<String, Channel>(), profiles.active().channels)
    }

    @Test
    fun onlyAnUnsetChannelIsFixedAtLaunch() = runBlocking {
        val home = profiles.active().id
        val work = requireNotNull(profiles.create(home, "Work"))
        profiles.setNewApps(work, ConnectionType.BYEDPI, emptyList())

        profiles.fixNewApps(ConnectionType.DIRECT)

        assertEquals(mapOf(home to ConnectionType.DIRECT, work to ConnectionType.BYEDPI), profiles.all().associate { it.id to it.newApps })
    }

    @Test
    fun aNewProgramIsLearnedByEveryProfileOnItsOwnDefaultChannel() = runBlocking {
        val home = profiles.active().id
        profiles.create(home, "Work")
        profiles.setNewApps(profiles.active().id, ConnectionType.BYEDPI, emptyList())

        profiles.learn(known)

        assertEquals(
            mapOf("" to setOf(Channel(ConnectionType.VPN)), "Work" to setOf(Channel(ConnectionType.BYEDPI))),
            profiles.all().associate { it.name to it.channels.values.toSet() }
        )
    }

    @Test
    fun localAppsStayOutOfTheVpnOnlyWhereItIsTheDefault() {
        val android = PlatformChannels(ConnectionType.VPN, localAppsBypass = true)
        val local = listOf("ru.example.app", "com.yandex.browser", "com.vkontakte.app", "com.vk.app", "COM.YANDEX.BROWSER")

        assertEquals(setOf(ConnectionType.BYPASS), local.map { android.channelOf(it, ConnectionType.VPN) }.toSet())
        assertEquals(ConnectionType.BYEDPI, android.channelOf("ru.example.app", ConnectionType.BYEDPI))
        assertEquals(ConnectionType.VPN, android.channelOf("com.example.vkclient", ConnectionType.VPN))
        assertEquals(ConnectionType.VPN, android.channelOf("com.rustore.app", ConnectionType.VPN))
        assertEquals(ConnectionType.VPN, PlatformChannels(ConnectionType.VPN).channelOf("ru.example.app", ConnectionType.VPN))
    }
}
