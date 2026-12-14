package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.server.ServerEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AppRulesTableTest {
    private val database = testDatabase()
    private val profiles = testProfiles(database)

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun learningAnAppThatAlreadyHasAChannelKeepsIt() = runBlocking {
        val server = database.serverDao().insert(ServerEntity(name = "Own", type = "vless", link = "vless://id@own.example:443", outboundJson = "{}"))
        database.assign(App("a.b", "A", isSystemApp = false, connectionType = ConnectionType.VPN, serverId = server))

        profiles.learn(listOf(InstalledApp("a.b", "A", isSystemApp = false, isLaunchable = true)))

        assertEquals(Channel(ConnectionType.VPN, server), database.channelOf("a.b"))
    }

    @Test
    fun aServerThatIsGoneIsNotBound() = runBlocking {
        database.assign(App("a.b", "A", isSystemApp = false, connectionType = ConnectionType.VPN, serverId = 7))

        assertEquals(Channel(ConnectionType.VPN), database.channelOf("a.b"))
    }

    @Test
    fun changingAChannelLeavesTheKnownNameAndPathAlone() = runBlocking {
        profiles.learn(listOf(InstalledApp("/opt/app/run", "Run", isSystemApp = false, isLaunchable = true, path = "/opt/app/1.2/run")))
        profiles.create(profiles.active().id, "Work")

        database.assign(App("/opt/app/run", "run", isSystemApp = false, connectionType = ConnectionType.DIRECT))

        assertEquals(listOf(AppEntity("/opt/app/run", "Run", isSystemApp = false, path = "/opt/app/1.2/run")), database.appDao().getAll())
    }
}
