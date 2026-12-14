package io.github.yulbax.erkin.data

import androidx.room.Room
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

    private fun discover(vararg paths: String, saved: List<App> = emptyList()) =
        ProcessInstalledApps.discover(paths.map { RunningProcess(it, isProgram = !it.startsWith("/usr/")) }, saved, own = OwnApp("ERKIN", null), ids = ProgramIds.Paths)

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
        val saved = listOf(App("Telegram", "Telegram", isSystemApp = false, path = "/opt/telegram/Telegram"))
        val apps = discover("/opt/telegram/Telegram", "/tmp/x/Telegram", saved = saved)
        assertEquals(listOf("Telegram", "/tmp/x/Telegram"), apps.map { it.packageName })
        assertEquals(listOf("/opt/telegram/Telegram", "/tmp/x/Telegram"), apps.map { it.path })
    }

    @Test
    fun aProgramUpdatedWhileRunningIsTheSameProgram() {
        val apps = ProcessInstalledApps.discover(
            listOf("/usr/bin/Hyprland (deleted)", "/usr/bin/Hyprland").map { RunningProcess(ProcessInstalledApps.executableOf(it), false) },
            saved = emptyList(),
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
            saved = emptyList(),
            own = OwnApp("ERKIN", null),
            ids = ProgramIds.Paths
        )
        assertEquals(listOf(false, true, false), apps.map { it.isSystemApp })
        assertEquals(listOf(true, false, true), apps.map { it.isLaunchable })
    }

    @Test
    fun aProgramSavedUnderAPathOfAnotherCaseIsTheSameProgram() {
        val saved = listOf(App("/opt/Firefox/firefox", "firefox", isSystemApp = false, path = "/opt/Firefox/firefox"))
        val apps = discover("/opt/firefox/firefox", saved = saved)
        assertEquals(listOf("/opt/Firefox/firefox"), apps.map { it.packageName })
    }

    @Test
    fun entriesOfOneProgramKeepTheOneWithItsOwnChannel() {
        val saved = listOf(
            App("firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = "/opt/firefox/firefox"),
            App("/opt/firefox/firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/firefox/firefox"),
            App("/opt/Firefox/Firefox", "Firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/Firefox/Firefox"),
            App("/opt/other/firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/other/firefox"),
            App("org.mozilla.firefox", "Firefox", isSystemApp = false, connectionType = ConnectionType.BYEDPI)
        )

        val merges = ProcessInstalledApps.duplicates(saved, ConnectionType.VPN, ProgramIds.Paths)

        assertEquals(listOf(AppMerge("firefox", listOf("/opt/firefox/firefox", "/opt/Firefox/Firefox"))), merges)
    }

    @Test
    fun entriesOfOneProgramWithoutTheirOwnChannelKeepTheOneSavedByPath() {
        val saved = listOf(
            App("firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/firefox/firefox"),
            App("/opt/firefox/firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/firefox/firefox")
        )

        val merges = ProcessInstalledApps.duplicates(saved, ConnectionType.VPN, ProgramIds.Paths)

        assertEquals(listOf(AppMerge("/opt/firefox/firefox", listOf("firefox"))), merges)
    }

    @Test
    fun theAppsListMergesEntriesOfOneProgramAndMovesTheirRules() = runBlocking {
        val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            database.appDao().addApps(
                listOf(
                    App("firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.VPN, path = "/opt/firefox/firefox"),
                    App("/opt/Firefox/firefox", "firefox", isSystemApp = false, connectionType = ConnectionType.DIRECT, path = "/opt/Firefox/firefox")
                )
            )
            database.routingRuleDao().append(RoutingRuleEntity(type = RuleMatch.DOMAIN.wire, value = "example.org", target = RuleTarget.VPN.wire, app = "firefox"))

            val apps = ProcessInstalledApps(database, OwnApp("ERKIN", null), scope, { emptyList() }, NoPrograms) { ConnectionType.VPN }
            apps.isLoading.first { !it }

            assertEquals(listOf("/opt/Firefox/firefox" to ConnectionType.DIRECT), database.appDao().getAllAppsSnapshot().map { it.packageName to it.connectionType })
            assertEquals(listOf("/opt/Firefox/firefox"), database.routingRuleDao().getAll().map { it.app })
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
