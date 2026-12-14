package io.github.yulbax.erkin.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListedAppsTest {
    private val notOwn: (String) -> Boolean = { false }

    private fun installed(path: String, isProcess: Boolean) = InstalledApp(path, File(path).name, isProcess, !isProcess, path)

    private fun catalogEntry(name: String, path: String) = InstalledApp(path, name, isSystemApp = false, isLaunchable = true, path = path)

    @Test
    fun removedProgramsAreForgottenButUnmountedDrivesAndUncheckedEntriesStay() {
        val root = Files.createTempDirectory("erkin-apps").toFile()
        try {
            val installed = File(root, "opt/telegram/Telegram").apply { parentFile.mkdirs(); writeText("") }
            File(root, "opt/other").mkdirs()
            val unmounted = File(root, "mnt/drive").apply { mkdirs() }
            fun app(id: String, path: String?) = App(id, File(id).name, isSystemApp = false, path = path)
            val saved = listOf(
                app("Telegram", installed.path),
                app("zen-bin", File(root, "opt/zen-browser-bin/zen-bin").path),
                app("game", File(unmounted, "games/game").path),
                app("Hyprland (deleted)", File(root, "usr/bin/Hyprland (deleted)").path),
                app("FRKN (deleted)", null),
                app("python3", null),
                app("running", File(root, "opt/gone/running").path)
            )

            val removed = ListedApps.removed(saved, runningIds = setOf("running"), ids = ProgramIds.Paths)

            assertEquals(listOf("zen-bin", "Hyprland (deleted)", "FRKN (deleted)"), removed)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun theListShowsProgramsInstalledAppsAndAnythingWithItsOwnChannel() {
        val running = listOf(installed("/usr/bin/ghostty", false), installed("/usr/bin/fish", true), installed("/usr/bin/curl", true))
        val saved = listOf(
            App("/usr/bin/curl", "curl", isSystemApp = true, connectionType = ConnectionType.BYEDPI, path = "/usr/bin/curl"),
            App("/usr/lib/firefox/firefox", "firefox", isSystemApp = true, connectionType = ConnectionType.VPN, path = "/usr/lib/firefox/firefox"),
            App("/home/u/tool", "tool", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/home/u/tool")
        )
        val catalog = listOf(
            catalogEntry("Firefox", "/usr/lib/firefox/firefox"),
            catalogEntry("Ghostty", "/usr/bin/ghostty"),
            catalogEntry("GIMP", "/usr/bin/gimp"),
            catalogEntry("Foot Server", "/usr/bin/foot"),
            catalogEntry("Foot", "/usr/bin/foot")
        )

        val apps = ListedApps.of(running, saved, catalog, ConnectionType.VPN, ProgramIds.Paths, notOwn)

        assertEquals(listOf("curl", "Firefox", "Foot", "Ghostty", "GIMP"), apps.map { it.name })
        assertTrue(apps.all { it.isRegular })
    }

    @Test
    fun oneProgramSavedByNameAndByPathIsListedOnceAndTracesStayHidden() {
        val root = Files.createTempDirectory("erkin-apps").toFile()
        try {
            val adb = File(root, "sdk/adb").apply { parentFile.mkdirs(); writeText("") }.path
            val cp = File(root, "bin/cp").apply { parentFile.mkdirs(); writeText("") }.path
            val gone = File(root, "versions/2.1.326").path
            val saved = listOf(
                App("adb", "adb", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = adb),
                App(adb, "adb", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = adb),
                App(cp, "cp", isSystemApp = false, connectionType = ConnectionType.VPN, path = cp),
                App(gone, "2.1", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = gone)
            )

            val apps = ListedApps.of(emptyList(), saved, emptyList(), ConnectionType.VPN, ProgramIds.Paths, notOwn)

            assertEquals(listOf(adb), apps.map { it.packageName })
        } finally {
            root.deleteRecursively()
        }
    }
}
