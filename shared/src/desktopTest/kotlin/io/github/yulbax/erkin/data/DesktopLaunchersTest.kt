package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.service.HostProcess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLaunchersTest {

    @Test
    fun theDesktopStartsProgramsDirectlyOrThroughItsOwnSystemdUnits() {
        assertEquals(true, DesktopLaunchers.startedByDesktop("Hyprland", "session-3.scope"))
        assertEquals(true, DesktopLaunchers.startedByDesktop("systemd", "app-org.kde.dolphin@1a2b.service"))
        assertEquals(false, DesktopLaunchers.startedByDesktop("systemd", "pipewire.service"))
        assertEquals(false, DesktopLaunchers.startedByDesktop("ghostty", "app-ghostty-surface-transient-42.scope"))
        assertEquals(false, DesktopLaunchers.startedByDesktop(null, null))
    }

    @Test
    fun aFlatpakAppIsOneEntryUnderItsIdWhetherOrNotItRuns() {
        val running = ProcessInstalledApps.discover(
            listOf(
                RunningProcess("/usr/bin/bwrap", isProgram = true, packaged = "org.telegram.desktop"),
                RunningProcess("/app/bin/Telegram", isProgram = true, packaged = "org.telegram.desktop"),
                RunningProcess("/usr/bin/xdg-dbus-proxy", isProgram = true, packaged = "org.telegram.desktop")
            ),
            known = emptyList(),
            own = OwnApp("ERKIN", null),
            ids = ProgramIds.Paths
        )
        assertEquals(listOf("org.telegram.desktop"), running.map { it.packageName })
        assertNull(running.single().path)

        val catalog = listOf(
            CatalogEntry.packaged("Telegram", "org.telegram.desktop", null),
            CatalogEntry.packaged("Discord", "com.discordapp.Discord", null)
        )
        val apps = ListedApps.of(running, emptyList(), catalog.map { it.asInstalledApp() }, ConnectionType.VPN, ProgramIds.Paths, OwnApp("ERKIN", null)::isOwn)
        assertEquals(
            listOf("Discord" to "com.discordapp.Discord", "Telegram" to "org.telegram.desktop"),
            apps.map { it.name to it.packageName }.sortedBy { it.first }
        )
    }

    @Test
    fun theHostTableTellsProgramsTheirOwnerAndFlatpakApps() {
        val table = listOf(
            HostProcess(1, 0, null, "systemd"),
            HostProcess(10, 1, "/usr/bin/Hyprland", "Hyprland", "session-3.scope"),
            HostProcess(20, 10, "/usr/bin/ghostty", "ghostty", "session-3.scope"),
            HostProcess(30, 20, "/usr/bin/fish", "fish", "session-3.scope", owner = "/usr/bin/ghostty"),
            HostProcess(40, 30, "/usr/bin/curl", "curl", "session-3.scope", owner = "/usr/bin/ghostty (deleted)"),
            HostProcess(45, 10, "/usr/bin/bwrap", "bwrap", "app-flatpak-org.telegram.desktop-1.scope", "org.telegram.desktop"),
            HostProcess(50, 45, "/app/bin/Telegram", "Telegram", "app-flatpak-org.telegram.desktop-1.scope", "org.telegram.desktop")
        )
        val running = DesktopLaunchers.running(table).associateBy { it.executable }

        assertEquals(setOf("/usr/bin/Hyprland", "/usr/bin/ghostty", "/usr/bin/fish", "/usr/bin/curl", "/usr/bin/bwrap", "/app/bin/Telegram"), running.keys)
        assertTrue(running.getValue("/usr/bin/ghostty").isProgram)
        assertEquals(false, running.getValue("/usr/bin/fish").isProgram)
        assertEquals("/usr/bin/ghostty", running.getValue("/usr/bin/curl").owner)
        assertEquals(null, running.getValue("/usr/bin/ghostty").owner)
        assertEquals(listOf("org.telegram.desktop", "org.telegram.desktop"), listOf(running.getValue("/usr/bin/bwrap").packaged, running.getValue("/app/bin/Telegram").packaged))
        assertTrue(running.getValue("/app/bin/Telegram").isProgram)
    }

    @Test
    fun aSnapServiceIsNotAProgram() {
        val running = DesktopLaunchers.running(
            listOf(
                HostProcess(1, 0, "/usr/lib/systemd/systemd", "systemd"),
                HostProcess(20, 1, "/snap/brave/512/opt/brave.com/brave/brave", "brave", unit = "snap.brave.brave-1d69.scope", packaged = "snap.brave"),
                HostProcess(21, 1, "/snap/snapd-desktop-integration/343/bin/daemon", "daemon", unit = "snap.snapd-desktop-integration.daemon.service", packaged = "snap.snapd-desktop-integration")
            )
        )

        assertEquals(listOf(false, true, false), running.map { it.isProgram })
    }
}
