package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppChannelsTest {
    private val terminal = App("/usr/bin/ghostty", "ghostty", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = "/usr/bin/ghostty")

    private fun program(path: String, owner: String? = null) =
        InstalledApp(path, path.substringAfterLast('/'), isSystemApp = false, isLaunchable = true, path = path, owner = owner)

    @Test
    fun aProgramStartedFromATerminalShowsTheTerminalChannel() {
        val firefox = appInfos(listOf(program("/usr/lib/firefox/firefox", owner = "/usr/bin/ghostty")), listOf(terminal), ConnectionType.VPN).single()

        assertEquals(ConnectionType.DIRECT, firefox.connectionType)
        assertEquals("ghostty", firefox.inheritedFrom)
    }

    @Test
    fun aProgramWithItsOwnChannelWinsOverTheTerminal() {
        val python = App("/usr/bin/python3.14", "python3.14", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/usr/bin/python3.14")
        val script = appInfos(listOf(program("/usr/bin/python3.14", owner = "/usr/bin/ghostty")), listOf(terminal, python), ConnectionType.DIRECT).single()

        assertEquals(ConnectionType.VPN, script.connectionType)
        assertNull(script.inheritedFrom)
    }

    @Test
    fun aChildOfARuledProgramShowsThatProgramsChannel() {
        val git = App("/usr/bin/git", "git", isSystemApp = false, connectionType = ConnectionType.BYEDPI)
        val ssh = appInfos(listOf(program("/usr/bin/ssh", owner = "/usr/bin/git")), listOf(terminal, git), ConnectionType.VPN).single()

        assertEquals(ConnectionType.BYEDPI, ssh.connectionType)
        assertEquals("git", ssh.inheritedFrom)
    }

    @Test
    fun aProgramStartedByTheDesktopKeepsItsOwnChannel() {
        val firefox = App("/usr/lib/firefox/firefox", "Firefox", isSystemApp = false, connectionType = ConnectionType.BYEDPI, path = "/usr/lib/firefox/firefox")
        val shown = appInfos(listOf(program("/usr/lib/firefox/firefox")), listOf(terminal, firefox), ConnectionType.VPN).single()

        assertEquals(ConnectionType.BYEDPI, shown.connectionType)
        assertNull(shown.inheritedFrom)
    }

    @Test
    fun withInheritanceAPickedNewAppsChannelIsKeptAndTheRestInherits() {
        val curl = App("/usr/bin/curl", "curl", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/usr/bin/curl")
        val shown = appInfos(
            listOf(program("/usr/bin/curl", owner = "/usr/bin/ghostty"), program("/usr/bin/wget", owner = "/usr/bin/ghostty")),
            listOf(terminal, curl),
            ConnectionType.VPN,
            inheritsChannels = true
        )

        assertEquals(listOf(ConnectionType.VPN, ConnectionType.DIRECT), shown.map { it.connectionType })
        assertEquals(listOf(false, true), shown.map { it.inherits })
        assertEquals(listOf(null, "ghostty"), shown.map { it.inheritedFrom })
    }

    @Test
    fun everyAppAddsUnlistedProgramsThatFollowWhoeverStartsThem() {
        val bash = App("/usr/bin/bash", "bash", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/usr/bin/bash")
        val listed = appInfos(listOf(program("/usr/bin/bash"), program("/usr/lib/firefox/firefox")), listOf(bash), ConnectionType.DIRECT, inheritsChannels = true)
        val everything = everyApp(
            listed,
            listOf(program("/usr/bin/bash"), program("/usr/bin/awk"), program("/usr/bin/ssh", owner = "/usr/bin/bash"), program("/usr/lib/firefox/firefox")),
            listOf(bash),
            ConnectionType.DIRECT,
            inherits = true
        )

        assertEquals(listOf("awk", "bash", "firefox", "ssh"), everything.map { it.name })
        assertEquals(listOf(true, false, false, false), everything.map { it.inheritsFromLauncher })
        assertEquals(ConnectionType.VPN, everything.single { it.name == "ssh" }.connectionType)
        assertEquals(listOf(AppFilter.Inherits), listOf(AppFilter.Inherits).filter { filter -> everything.any(filter::matches) })
        assertEquals(emptyList<String>(), everything.filter(AppFilter.Channel(ConnectionType.DIRECT)::matches).map { it.name }.filter { it == "awk" })
    }

    @Test
    fun anOwnerOnTheDefaultChannelPassesTheDefaultDown() {
        val onDefault = terminal.copy(connectionType = ConnectionType.VPN)
        val shown = appInfos(listOf(program("/usr/bin/curl", owner = "/usr/bin/ghostty")), listOf(onDefault), ConnectionType.VPN).single()

        assertEquals(ConnectionType.VPN, shown.connectionType)
        assertEquals("ghostty", shown.inheritedFrom)
    }

    @Test
    fun anUnsavedProgramShowsTheChannelForNewApps() {
        val app = InstalledApp("C:\\Apps\\Zoom.exe", "Zoom", isSystemApp = false, isLaunchable = true, path = "C:\\Apps\\Zoom.exe")
        assertEquals(ConnectionType.DIRECT, appInfos(listOf(app), emptyList(), ConnectionType.DIRECT).single().connectionType)
    }

    @Test
    fun aSystemAppWithoutALauncherIsListedApartWhereThePlatformSeparatesThem() {
        val service = InstalledApp("com.android.phone", "Phone Services", isSystemApp = true, isLaunchable = false)
        val camera = InstalledApp("com.android.camera", "Camera", isSystemApp = true, isLaunchable = true)
        val installed = listOf(service, camera)

        assertEquals(listOf(true, false), appInfos(installed, emptyList(), ConnectionType.VPN, systemApart = true).map { it.listedUnderSystem })
        assertEquals(listOf(false, false), appInfos(installed, emptyList(), ConnectionType.VPN).map { it.listedUnderSystem })
    }

    @Test
    fun aConnectionFindsItsAppByIdOrByPath() {
        val apps = appInfos(
            listOf(
                InstalledApp("org.telegram.desktop", "Telegram", isSystemApp = false, isLaunchable = true, path = null),
                InstalledApp("/opt/zen-browser-bin/zen-bin", "Zen Browser", isSystemApp = false, isLaunchable = true, path = "/opt/zen-browser-bin/zen-bin"),
                InstalledApp("C:\\Apps\\Tool.exe", "Tool", isSystemApp = false, isLaunchable = true, path = "C:\\Apps\\Tool.exe")
            ),
            listOf(App("org.telegram.desktop", "Telegram", isSystemApp = false, connectionType = ConnectionType.DIRECT)),
            ConnectionType.VPN
        )
        val lookup = AppLookup(apps)

        val telegram = lookup.find("org.telegram.desktop", "/app/bin/Telegram")
        assertEquals("Telegram" to null, telegram?.name to telegram?.path)
        assertEquals(ConnectionType.DIRECT, telegram?.connectionType)
        assertEquals("Zen Browser", lookup.find("zen-bin", "/opt/zen-browser-bin/zen-bin")?.name)
        assertEquals("Tool", lookup.find("Tool.exe", "c:\\apps\\tool.exe")?.name)
        assertNull(lookup.find("curl", "/usr/bin/curl"))
        assertNull(lookup.find("curl", ""))
    }
}
