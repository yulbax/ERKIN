package io.github.yulbax.erkin.cli

import androidx.room.Room
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.BackupSelection
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.profile.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.profile.HttpSubscriptionProfileSource
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.service.ServiceEngine
import io.github.yulbax.erkin.service.ServiceLatencyTester
import io.github.yulbax.erkin.service.ServiceRuleListStore
import io.github.yulbax.erkin.service.ServiceSiteTester
import io.github.yulbax.erkin.util.FileAppLog
import io.github.yulbax.erkin.util.LogSource
import io.github.yulbax.erkin.vpn.ByeDpiSiteCheck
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
import io.github.yulbax.erkin.vpn.mihomo.DesktopOs
import io.github.yulbax.erkin.vpn.mihomo.ResolvConfDns
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.selects.select
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class CliApp(workDir: String) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val log = FileAppLog(Path(workDir, LOG_FILE)) { level, tag, text -> println("${level.symbol}/$tag: ${ConsoleText.of(text)}") }
    private val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), APPS_CAN_BYPASS)
    private val downloadRoute = DownloadRoute()
    private val identity = HostIdentity.source()
    private val siteLists = ByeDpiSiteLists(database, HostIdentity::language)
    private val profiles = ProfileRepository(
        database,
        database.profileDao(),
        HttpSubscriptionProfileSource(downloadRoute) { identity.current },
        log
    )
    private val backups = ConfigBackupRepository(database, profiles, siteLists, identity, APPS_CAN_BYPASS)
    private val core = CoreService(workDir, log)
    private val store = RoomVpnSessionStore(database, profiles, DueSubscriptionRefresher(profiles, log), NEW_APPS_CHANNEL)
    private val state = VpnStateRepository()
    private val host = CliHost()
    private val controller: VpnController

    init {
        val ruleLists = RuleListDatabase(
            ServiceRuleListStore(core, Path(workDir, STAGING_DIR), PosixFiles::modifiedAt),
            database.ruleListDao(),
            downloadRoute
        )
        val probe = ServerLatencyProbe(store, { state.stats.value.byeDpiPort }, ServiceLatencyTester(core))
        val checks = ServerChecks(probe, ProbeResults(), log)
        val sessions = VpnSessionFactory(store, state, ruleLists, downloadRoute, ByeDpiSiteCheck(ServiceSiteTester(core), siteLists::active), log, checks)
        controller = VpnController(scope, VpnCommandBus(), state, host, log) { controller ->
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
    }

    suspend fun run(config: Path, stopSignal: Deferred<Int>): Int {
        val backup = backups.inspect { SystemFileSystem.source(config).buffered() }
            ?: return failure("$config is not an ERKIN config export")
        backups.apply(backup, EVERYTHING).error?.let { return failure("could not import $config: $it") }
        controller.start(token = null, systemInitiated = false)
        select {
            stopSignal.onAwait {
                controller.stop(token = null, force = true, end = SessionEnd.QUIT)
                host.stopped.await()
            }
            host.stopped.onAwait { }
        }
        return if (state.state.value is VpnState.Error) EXIT_FAILED else EXIT_OK
    }

    private fun failure(message: String): Int {
        log.e(TAG, message)
        return EXIT_FAILED
    }

    override fun close() {
        core.close()
        scope.cancel()
        database.close()
    }

    private class CliHost : VpnHost {
        val stopped = CompletableDeferred<Unit>()

        override fun onSessionStarting() = Unit

        override fun onSessionStarted() = Unit

        override fun allowsUserStop(): Boolean = true

        override fun onSessionStopped(stopToken: Int?, stopHost: Boolean, end: SessionEnd) {
            stopped.complete(Unit)
        }
    }

    companion object {
        const val EXIT_OK = 0
        const val EXIT_FAILED = 1
        private const val TAG = "ErkinCli"
        private const val LOG_FILE = "erkin.log"
        private const val STAGING_DIR = "staging"
        private const val APPS_CAN_BYPASS = false
        private val NEW_APPS_CHANNEL = ConnectionType.VPN
        private val EVERYTHING = BackupSelection(settings = true, apps = true, profiles = true, rules = true, hwid = true)
    }
}
