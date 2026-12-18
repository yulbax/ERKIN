package io.github.yulbax.erkin.cli

import androidx.room.Room
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.update.TerminalUpdater
import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.DataFiles
import io.github.yulbax.erkin.data.BackupSection
import io.github.yulbax.erkin.data.BackupSelection
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.ProcessInstalledApps
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.byedpi.ByeDpiHistory
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.HttpSubscriptionServerSource
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.service.ServiceConnectionTable
import io.github.yulbax.erkin.service.ServiceEngine
import io.github.yulbax.erkin.service.ServiceLatencyTester
import io.github.yulbax.erkin.service.ServiceGeoDataStore
import io.github.yulbax.erkin.service.ServiceRuleListStore
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.vpn.BackgroundRefresher
import io.github.yulbax.erkin.vpn.StoredRuleDownloads
import io.github.yulbax.erkin.service.ServiceSiteTester
import io.github.yulbax.erkin.ui.viewmodel.AppsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel
import io.github.yulbax.erkin.ui.viewmodel.ChainsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ServersViewModel
import io.github.yulbax.erkin.ui.viewmodel.RuleSetsViewModel
import io.github.yulbax.erkin.ui.viewmodel.RulesViewModel
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ProfilesViewModel
import io.github.yulbax.erkin.ui.viewmodel.SiteListsViewModel
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import io.github.yulbax.erkin.util.CrashLog
import io.github.yulbax.erkin.util.catchUncaught
import io.github.yulbax.erkin.util.FileAppLog
import io.github.yulbax.erkin.util.LogSource
import io.github.yulbax.erkin.util.VpnLauncher
import io.github.yulbax.erkin.vpn.ByeDpiSiteCheck
import io.github.yulbax.erkin.vpn.ByeDpiStrategyRunner
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.ProbeUrls
import io.github.yulbax.erkin.vpn.ServerChecks
import io.github.yulbax.erkin.vpn.ServerLatencyProbe
import io.github.yulbax.erkin.vpn.SessionEnd
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.VpnController
import io.github.yulbax.erkin.vpn.VpnHost
import io.github.yulbax.erkin.vpn.VpnSessionFactory
import io.github.yulbax.erkin.vpn.VpnState
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.connections.ConnectionMonitor
import io.github.yulbax.erkin.vpn.core.TestNetwork
import io.github.yulbax.erkin.vpn.core.TestNetworkSource
import io.github.yulbax.erkin.vpn.mihomo.DesktopOs
import io.github.yulbax.erkin.vpn.mihomo.ResolvConfDns
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.plus
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class CliApp(workDir: String, dataDir: String, echoLog: Boolean) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val logFile = Path(dataDir, DataFiles.LOG)
    private val log = FileAppLog(logFile) { level, tag, text -> if (echoLog) println("${level.symbol}/$tag: ${ConsoleText.of(text)}") }
    private val channels = PlatformChannels(NEW_APPS_CHANNEL, inherits = DesktopOs.LINUX.inheritsChannels)
    private val database = AppDatabase.build(Room.databaseBuilder<AppDatabase>(Path(dataDir, AppDatabase.FILE_NAME).toString()), APPS_CAN_BYPASS, channels)
    private val settings = SettingsRepository(database, database.settingsDao())
    private val downloadRoute = DownloadRoute()
    private val identity = HostIdentity.source(Path(dataDir))
    private val catalog = CatalogStore(Path(dataDir, CatalogStore.DIRECTORY), downloadRoute, log)
    private val siteLists = ByeDpiSiteLists(database, { Tr.language }, catalog.catalog)
    private val servers = ServerRepository(
        database,
        database.serverDao(),
        HttpSubscriptionServerSource(downloadRoute) { identity.current },
        log
    )
    private val profiles = ProfileRepository(database, channels)
    private val backups = ConfigBackupRepository(database, profiles, servers, siteLists, identity, APPS_CAN_BYPASS)
    private val core = CoreService(workDir, log)
    private val siteCheck = ByeDpiSiteCheck(ServiceSiteTester(core), siteLists::active)
    private val dueSubscriptions = DueSubscriptionRefresher(servers, settings, log)
    private val store = RoomVpnSessionStore(database, settings, profiles, servers, dueSubscriptions, catalog)
    private val state = VpnStateRepository()
    private val host = CliHost()
    private val commands = VpnCommandBus()
    private val probeResults = ProbeResults()
    private val updater = TerminalUpdater(downloadRoute, Path(workDir, UPDATE_DIR), log)
    private val ruleLists: RuleListDatabase
    private val geo: GeoDatabase
    private val library: CatalogLibrary
    private val checks: ServerChecks
    private val controller: VpnController

    init {
        CrashLog(log).catchUncaught()
        ruleLists = RuleListDatabase(
            ServiceRuleListStore(core, Path(workDir, STAGING_DIR), PosixFiles::modifiedAt),
            database.ruleListDao(),
            downloadRoute
        )
        val probe = ServerLatencyProbe(store, { state.stats.value.byeDpiPort }, ServiceLatencyTester(core))
        checks = ServerChecks(probe, probeResults, log)
        geo = GeoDatabase(
            ServiceGeoDataStore(core, Path(workDir, STAGING_DIR), PosixFiles::modifiedAt),
            database.geoBaseDao(),
            downloadRoute
        )
        library = CatalogLibrary(database, catalog.catalog, ruleLists, geo)
        val sessions = VpnSessionFactory(store, state, StoredRuleDownloads(ruleLists, geo, log), downloadRoute, siteCheck, log, checks)
        controller = VpnController(scope, commands, state, host, log) { controller ->
            sessions.create(
                controller = controller,
                scope = scope,
                engine = ServiceEngine(
                    service = core,
                    directProcesses = listOf(CiadpiImage.processName),
                    desktopOs = DesktopOs.LINUX,
                    systemDns = { ResolvConfDns.detect() },
                    listener = controller,
                    log = log
                ),
                byeDpi = EmbeddedCiadpi(core.protectPath, log.of(LogSource.BYEDPI)),
                byeDpiHealthProbeUrl = ProbeUrls.BYEDPI,
                ownPackage = ""
            )
        }
        controller.launch()
        BackgroundRefresher(dueSubscriptions, servers, ruleLists, geo, catalog, library, commands, log).launchIn(scope)
    }

    val models: TuiModels by lazy {
        val stored = StoredDataCache(settings, profiles, servers, log)
        val installedApps = ProcessInstalledApps(
            profiles = profiles,
            own = CliPrograms.own,
            scope = scope + Dispatchers.IO,
            hostProcesses = { ruled -> core.running()?.processes(ruled).orEmpty() },
            programs = CliPrograms { Tr.language }
        )
        val routingRules = RoutingRuleRepository(database)
        val monitor = ConnectionMonitor(ServiceConnectionTable(core), state, log, scope)
        TuiModels(
            connection = ConnectionViewModel(VpnLauncher(::connect), state, stored, settings, commands),
            servers = ServersViewModel(servers, profiles, settings, checks, probeResults, log, state, stored, ruleLists) { "Group $it" },
            apps = AppsViewModel(installedApps, settings, profiles, state, probeResults, stored),
            connections = ConnectionsViewModel(monitor, installedApps, profiles, servers, state, routingRules, probeResults, stored, catalog),
            rules = RulesViewModel(routingRules, profiles, settings, ruleLists, library, catalog, geo, commands, state, installedApps, probeResults, stored),
            ruleSets = RuleSetsViewModel(ruleLists, geo, catalog, library, routingRules, profiles, commands, state, installedApps, probeResults, stored),
            chains = ChainsViewModel(servers, settings, state, probeResults, stored),
            byeDpi = ByeDpiViewModel(
                settings,
                profiles,
                ByeDpiHistory(database, profiles),
                ByeDpiStrategyRunner(
                    newProcess = { EmbeddedCiadpi(core.protectPath, log.of(LogSource.BYEDPI)) },
                    siteCheck = siteCheck,
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                    log = log
                ),
                TestNetworkSource.fixed(TestNetwork.Unknown),
                siteLists,
                catalog
            ),
            profiles = ProfilesViewModel(profiles, stored),
            siteLists = SiteListsViewModel(siteLists),
            settings = SettingsViewModel(settings, profiles, backups, servers, installedApps, identity, stored),
            diagnostics = CliDiagnostics(log, core, identity, servers),
            update = updater.state
        )
    }

    suspend fun import(config: Path): Int {
        val backup = backups.inspect { SystemFileSystem.source(config).buffered() }
            ?: return failure("$config is not an ERKIN config export")
        val selection = BackupSelection.defaultFor(BackupSection.offeredBy(backup))
        backups.apply(backup, selection, activate = true).error?.let { return failure("could not import $config: $it") }
        log.i(TAG, "imported $config")
        return EXIT_OK
    }

    suspend fun runHeadless(stopSignal: Deferred<Int>): Int = coroutineScope {
        val stops = host.stops.value
        connect()
        val ended = async { host.stops.first { it > stops } }
        select {
            stopSignal.onAwait { shutdown() }
            ended.onAwait { }
        }
        ended.cancel()
        if (state.state.value is VpnState.Error) EXIT_FAILED else EXIT_OK
    }

    fun watchUpdates() {
        updater.launchIn(scope)
    }

    fun reportTuiFailure(error: Throwable) = log.e(TAG, "terminal interface failed", error)

    suspend fun shutdown() {
        val current = state.state.value
        if (!current.isActive && !current.isBusy) return
        val stops = host.stops.value
        controller.stop(token = null, force = true, end = SessionEnd.QUIT)
        withTimeoutOrNull(SHUTDOWN_TIMEOUT) { host.stops.first { it > stops } }
    }

    private fun connect() = controller.start(token = null, systemInitiated = false)

    private fun failure(message: String): Int {
        log.e(TAG, message)
        return EXIT_FAILED
    }

    override fun close() {
        core.close()
        scope.cancel()
    }

    private class CliHost : VpnHost {
        val stops = MutableStateFlow(0)

        override fun onSessionStarting() = Unit

        override fun onSessionStarted() = Unit

        override fun allowsUserStop(): Boolean = true

        override fun onSessionStopped(stopToken: Int?, stopHost: Boolean, end: SessionEnd) {
            stops.update { it + 1 }
        }
    }

    companion object {
        const val EXIT_OK = 0
        const val EXIT_FAILED = 1
        private const val TAG = "ErkinCli"
        private val SHUTDOWN_TIMEOUT = 15.seconds
        private const val STAGING_DIR = "staging"
        private const val UPDATE_DIR = "update"
        const val APPS_CAN_BYPASS = false
        private val NEW_APPS_CHANNEL = ConnectionType.VPN
    }
}
