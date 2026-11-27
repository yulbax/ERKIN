package io.github.yulbax.erkin.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class NewAppsChannelTest {
    private val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = false)
    private val settings = SettingsRepository(database, database.settingsDao())
    private val known = listOf(
        InstalledApp("/usr/bin/ghostty", "Ghostty", isSystemApp = false, isLaunchable = true, path = "/usr/bin/ghostty"),
        InstalledApp("/usr/bin/zen-bin", "Zen", isSystemApp = false, isLaunchable = true, path = "/usr/bin/zen-bin")
    )

    @After
    fun close() = database.close()

    @Test
    fun knownProgramsKeepTheChannelTheyShowedAndOnlyNewOnesTakeTheNewChannel() = runBlocking {
        database.appDao().addApps(listOf(App("/usr/bin/zen-bin", "Zen", isSystemApp = false, ConnectionType.BYEDPI, path = "/usr/bin/zen-bin")))

        settings.changeNewAppsChannel(ConnectionType.DIRECT, known, platformDefault = ConnectionType.VPN)

        val saved = database.appDao().getAllAppsSnapshot().associate { it.packageName to it.connectionType }
        assertEquals(mapOf("/usr/bin/ghostty" to ConnectionType.VPN, "/usr/bin/zen-bin" to ConnectionType.BYEDPI), saved)
        assertEquals(ConnectionType.DIRECT, settings.settings.first().newAppsConnectionType(ConnectionType.VPN))
    }

    @Test
    fun choosingTheSameChannelPinsNothing() = runBlocking {
        settings.changeNewAppsChannel(ConnectionType.VPN, known, platformDefault = ConnectionType.VPN)

        assertEquals(emptyList<App>(), database.appDao().getAllAppsSnapshot())
    }
}
