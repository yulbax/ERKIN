package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.testDatabase
import io.github.yulbax.erkin.data.testProfiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InheritedChannelsTest {
    private val linux = PlatformChannels(ConnectionType.VPN, inherits = true)
    private val database = testDatabase()
    private val profiles = testProfiles(database, linux)

    @After
    fun close() = database.close()

    @Test
    fun aLearnedProgramIsKnownButKeepsInheriting() = runBlocking {
        profiles.learn(listOf(InstalledApp(CURL, "curl", isSystemApp = false, isLaunchable = false, path = CURL)))

        assertEquals(emptyMap<String, Channel>(), profiles.active().channels)
        assertEquals(listOf(CURL), profiles.knownApps.first().map { it.packageName })
    }

    @Test
    fun aPickedChannelIsOwnEvenWhenItMatchesNewApps() = runBlocking {
        profiles.setChannels(profiles.active().id, listOf(program(CURL, ConnectionType.VPN)))

        assertEquals(mapOf(CURL to Channel(ConnectionType.VPN)), profiles.active().ownChannels)
    }

    @Test
    fun inheritingDropsThePickedChannel() = runBlocking {
        val id = profiles.active().id
        profiles.setChannels(id, listOf(program(CURL, ConnectionType.DIRECT), program(BASH, ConnectionType.DIRECT)))

        profiles.inherit(id, listOf(CURL))

        assertEquals(setOf(BASH), profiles.active().channels.keys)
    }

    @Test
    fun anotherNewAppsChannelLeavesPickedChannelsAndInheritanceAlone() = runBlocking {
        val id = profiles.active().id
        profiles.setChannels(id, listOf(program(CURL, ConnectionType.VPN)))

        profiles.setNewApps(id, ConnectionType.DIRECT, listOf(InstalledApp(BASH, "bash", isSystemApp = false, isLaunchable = false, path = BASH)))

        val profile = profiles.active()
        assertEquals(mapOf(CURL to Channel(ConnectionType.VPN)), profile.ownChannels)
        assertFalse(BASH in profile.channels)
    }

    @Test
    fun withoutInheritanceAChannelMatchingNewAppsIsNotOwn() = runBlocking {
        val android = testProfiles(database, PlatformChannels(ConnectionType.VPN))
        android.setChannels(android.active().id, listOf(program(CURL, ConnectionType.VPN)))

        assertTrue(android.active().ownChannels.isEmpty())
    }

    @Test
    fun aBackupWithEveryAppKeepsOnlyOwnChannelsWhenImportedOnLinux() {
        val channels = mapOf(CURL to Channel(ConnectionType.VPN), BASH to Channel(ConnectionType.DIRECT))

        assertEquals(mapOf(BASH to Channel(ConnectionType.DIRECT)), linux.imported(channels, ConnectionType.VPN, explicit = false))
        assertEquals(channels, linux.imported(channels, ConnectionType.VPN, explicit = true))
        assertEquals(channels, PlatformChannels(ConnectionType.VPN).imported(channels, ConnectionType.VPN, explicit = true))
    }

    private fun program(path: String, type: ConnectionType) = App(path, path.substringAfterLast('/'), isSystemApp = false, type, path)

    private companion object {
        const val CURL = "/usr/bin/curl"
        const val BASH = "/usr/bin/bash"
    }
}
