package io.github.yulbax.erkin.data

import androidx.room.Room
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.service.HostProcess
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessInstalledAppsTest {

    private fun discover(vararg paths: String, known: List<AppEntity> = emptyList()) =
        ProcessInstalledApps.discover(paths.map { RunningProcess(it, isProgram = !it.startsWith("/usr/")) }, known, own = OwnApp("ERKIN", null), ids = ProgramIds.Paths)

    @Test
    fun aProgramIsKeyedByItsPath() {
        val apps = discover("/opt/telegram/Telegram", "/opt/telegram/Telegram", "/opt/erkin/bin/ERKIN")
        assertEquals(listOf("/opt/telegram/Telegram"), apps.map { it.packageName })
        assertEquals(listOf("Telegram"), apps.map { it.name })
    }

    @Test
    fun copiesWithTheSameNameAreSeparatePrograms() {
        val apps = discover("/usr/bin/python3", "/home/u/venv/bin/python3")
        assertEquals(listOf("/usr/bin/python3", "/home/u/venv/bin/python3"), apps.map { it.packageName })
        assertEquals(listOf(true, false), apps.map { it.isSystemApp })
    }

    @Test
    fun aProgramSavedByNameKeepsItsEntryOnlyAtItsOwnPath() {
        val known = listOf(AppEntity("Telegram", "Telegram", isSystemApp = false, path = "/opt/telegram/Telegram"))
        val apps = discover("/opt/telegram/Telegram", "/tmp/x/Telegram", known = known)
        assertEquals(listOf("Telegram", "/tmp/x/Telegram"), apps.map { it.packageName })
        assertEquals(listOf("/opt/telegram/Telegram", "/tmp/x/Telegram"), apps.map { it.path })
    }

    @Test
    fun aProgramUpdatedWhileRunningIsTheSameProgram() {
        val apps = ProcessInstalledApps.discover(
            listOf("/usr/bin/Hyprland (deleted)", "/usr/bin/Hyprland").map { RunningProcess(ProcessInstalledApps.executableOf(it), false) },
            known = emptyList(),
            own = OwnApp("ERKIN", null),
            ids = ProgramIds.Paths
        )
        assertEquals(listOf("/usr/bin/Hyprland"), apps.map { it.packageName })
    }

    @Test
    fun onLinuxOnlyWhatTheDesktopStartedIsAProgram() {
        val apps = ProcessInstalledApps.discover(
            listOf(
                RunningProcess("/usr/bin/ghostty", isProgram = true),
                RunningProcess("/usr/bin/fish", isProgram = false),
                RunningProcess("/opt/Discord/Discord", isProgram = true),
                RunningProcess("/opt/Discord/Discord", isProgram = false)
            ),
            known = emptyList(),
            own = OwnApp("ERKIN", null),
            ids = ProgramIds.Paths
        )
        assertEquals(listOf(false, true, false), apps.map { it.isSystemApp })
        assertEquals(listOf(true, false, true), apps.map { it.isLaunchable })
    }

    @Test
    fun aProgramSavedUnderAPathOfAnotherCaseIsTheSameProgram() {
        val known = listOf(AppEntity("/opt/Firefox/firefox", "firefox", isSystemApp = false, path = "/opt/Firefox/firefox"))
        val apps = discover("/opt/firefox/firefox", known = known)
        assertEquals(listOf("/opt/Firefox/firefox"), apps.map { it.packageName })
    }

    @Test
    fun entriesPointingToOneProgramAreDuplicates() {
        val known = listOf(
            AppEntity("firefox", "firefox", isSystemApp = false, path = "/opt/firefox/firefox"),
            AppEntity("/opt/firefox/firefox", "firefox", isSystemApp = false, path = "/opt/firefox/firefox"),
            AppEntity("/opt/Firefox/Firefox", "Firefox", isSystemApp = false, path = "/opt/Firefox/Firefox"),
            AppEntity("/opt/other/firefox", "firefox", isSystemApp = false, path = "/opt/other/firefox"),
            AppEntity("org.mozilla.firefox", "Firefox", isSystemApp = false)
        )

        val groups = ProcessInstalledApps.duplicates(known, ProgramIds.Paths)

        assertEquals(listOf(listOf("firefox", "/opt/firefox/firefox", "/opt/Firefox/Firefox")), groups.map { same -> same.map { it.packageName } })
    }

    @Test
    fun eachProfileKeepsTheChannelItGaveTheProgramItself() {
        val same = listOf(
            AppEntity("firefox", "firefox", isSystemApp = false, path = "/opt/firefox/firefox"),
            AppEntity("/opt/Firefox/firefox", "firefox", isSystemApp = false, path = "/opt/Firefox/firefox")
        )
        fun profile(id: Long, newApps: ConnectionType, channels: Map<String, Channel>) =
            Profile(ProfileId(id), "u$id", "", id == 1L, MainRoute.None, newApps, channels, emptyList(), "", NetworkOptions.DEFAULT)
        val profiles = listOf(
            profile(1, ConnectionType.VPN, mapOf("firefox" to Channel(ConnectionType.DIRECT), "/opt/Firefox/firefox" to Channel(ConnectionType.VPN))),
            profile(2, ConnectionType.DIRECT, mapOf("firefox" to Channel(ConnectionType.DIRECT), "/opt/Firefox/firefox" to Channel(ConnectionType.DIRECT))),
            profile(3, ConnectionType.DIRECT, mapOf("firefox" to Channel(ConnectionType.VPN, serverId = 4)))
        )

        val merge = ProcessInstalledApps.merges(listOf(same), profiles, ProgramIds.Paths).single()

        assertEquals("/opt/Firefox/firefox", merge.keep)
        assertEquals(listOf("firefox"), merge.drop)
        assertEquals(
            mapOf(
                ProfileId(1) to Channel(ConnectionType.DIRECT),
                ProfileId(2) to Channel(ConnectionType.DIRECT),
                ProfileId(3) to Channel(ConnectionType.VPN, serverId = 4)
            ),
            merge.channels
        )
    }

    @Test
    fun theAppsListMergesEntriesOfOneProgramAndMovesTheirRules() = runBlocking {
        val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val profiles = testProfiles(database, PlatformChannels(ConnectionType.VPN))
            val active = profiles.active().id
            profiles.setChannels(
                active,
                listOf(
                    App("firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = "/opt/firefox/firefox"),
                    App("/opt/Firefox/firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/Firefox/firefox")
                )
            )
            database.routingRuleDao().append(active.value, RoutingRuleEntity(type = RuleMatch.DOMAIN.wire, value = "example.org", target = RuleTarget.VPN.wire, app = "firefox"))

            val apps = ProcessInstalledApps(profiles, OwnApp("ERKIN", null), scope, { emptyList() }, NoPrograms)
            apps.isLoading.first { !it }

            assertEquals(listOf("/opt/Firefox/firefox"), database.appDao().getAll().map { it.packageName })
            assertEquals(mapOf("/opt/Firefox/firefox" to Channel(ConnectionType.DIRECT)), profiles.active().channels)
            assertEquals(listOf("/opt/Firefox/firefox"), profiles.active().rules.map { it.app })
        } finally {
            scope.cancel()
            database.close()
        }
    }

    @Test
    fun theLauncherOfAFlatpakAppIsTheAppItself() = runBlocking {
        val launcher = "/home/u/.local/share/flatpak/app/com.google.Chrome/x86_64/stable/1fa5/export/bin/com.google.Chrome"
        val systemLauncher = "/var/lib/flatpak/app/com.google.Chrome/x86_64/stable/9c2e/export/bin/com.google.Chrome"
        val programs = object : HostPrograms by NoPrograms {
            override fun matching(query: String): List<String> = listOf(launcher, systemLauncher, "/usr/bin/chromium")
        }
        val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val profiles = testProfiles(database, PlatformChannels(ConnectionType.VPN))
            val active = profiles.active().id
            profiles.setChannels(
                active,
                listOf(
                    App(launcher, "com.google.Chrome", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = launcher),
                    App("com.google.Chrome", "com.google.Chrome", isSystemApp = false, connectionType = ConnectionType.VPN, path = null)
                )
            )

            val apps = ProcessInstalledApps(profiles, OwnApp("ERKIN", null), scope, { emptyList() }, programs)
            apps.isLoading.first { !it }

            assertEquals(mapOf("com.google.Chrome" to Channel(ConnectionType.DIRECT)), profiles.active().channels)
            assertEquals(
                listOf("com.google.Chrome" to null, "/usr/bin/chromium" to "/usr/bin/chromium"),
                apps.programsMatching("chrom").map { it.packageName to it.path }
            )
        } finally {
            scope.cancel()
            database.close()
        }
    }

    @Test
    fun aSnapAppKeepsItsChannelWhenItIsUpdated() = runBlocking {
        val before = "/snap/firefox/9036/usr/lib/firefox/firefox"
        val runner = "/usr/lib/snapd/snapd"
        val programs = object : HostPrograms by NoPrograms {
            override fun catalog() = listOf(CatalogEntry.packaged("Firefox", "snap.firefox", null).asInstalledApp())
            override fun running(hostProcesses: () -> List<HostProcess>) =
                listOf(RunningProcess("/snap/firefox/9362/usr/lib/firefox/firefox", isProgram = true, packaged = "snap.firefox"))
        }
        val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val profiles = testProfiles(database, PlatformChannels(ConnectionType.VPN))
            profiles.setChannels(
                profiles.active().id,
                listOf(
                    App(before, "firefox", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = before),
                    App(runner, "Firefox", isSystemApp = false, connectionType = ConnectionType.BLOCK, path = runner),
                    App("snap.firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = null)
                )
            )

            val apps = ProcessInstalledApps(profiles, OwnApp("ERKIN", null), scope, { emptyList() }, programs)
            val listed = apps.installedApps.first { it.isNotEmpty() }

            assertEquals(listOf("snap.firefox" to "Firefox"), listed.map { it.packageName to it.name })
            assertEquals(Channel(ConnectionType.DIRECT), profiles.active().channels["snap.firefox"])
        } finally {
            scope.cancel()
            database.close()
        }
    }

    private object NoPrograms : HostPrograms, ProgramIds by ProgramIds.Paths {
        override fun catalog(): List<InstalledApp> = emptyList()

        override fun running(hostProcesses: () -> List<HostProcess>): List<RunningProcess> = emptyList()

        override fun matching(query: String): List<String> = emptyList()
    }

    @Test
    fun erkinDoesNotListItselfByExecutableOrFlatpakId() {
        val own = OwnApp("ERKIN", "io.github.yulbax.erkin")
        assertTrue(own.isOwn("io.github.yulbax.erkin"))
        assertTrue(own.isOwn("/opt/erkin/bin/ERKIN"))
        assertEquals(false, own.isOwn("org.telegram.desktop"))
    }
}
