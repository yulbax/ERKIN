package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.vpn.connections.AppActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionAppsTest {

    private fun app(id: String, name: String?, path: String?, channel: ConnectionType?) =
        ConnectionApp(id, id, name, path, channel, serverId = null, activity = AppActivity(id, path.orEmpty(), emptyList()))

    @Test
    fun programsSharingANameShowWhereTheyLive() {
        val apps = listOf(
            app("C:\\Program Files\\Mozilla Firefox\\firefox.exe", "Firefox", "C:\\Program Files\\Mozilla Firefox\\firefox.exe", ConnectionType.VPN),
            app("D:\\Portable\\Firefox\\firefox.exe", "Firefox", "D:\\Portable\\Firefox\\firefox.exe", ConnectionType.DIRECT),
            app("D:\\Tools\\curl.exe", null, "D:\\Tools\\curl.exe", null),
            app("C:\\Windows\\System32\\curl.exe", null, "C:\\Windows\\System32\\curl.exe", null),
            app("C:\\Program Files\\Telegram\\Telegram.exe", "Telegram", "C:\\Program Files\\Telegram\\Telegram.exe", ConnectionType.VPN)
        ).withNamesakesLocated()

        assertEquals(
            listOf(
                "C:\\Program Files\\Mozilla Firefox\\firefox.exe",
                "D:\\Portable\\Firefox\\firefox.exe",
                "D:\\Tools\\curl.exe",
                "C:\\Windows\\System32\\curl.exe",
                null
            ),
            apps.map { it.location }
        )
    }
}
