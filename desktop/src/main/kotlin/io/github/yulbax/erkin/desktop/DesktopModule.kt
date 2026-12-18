package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.service.ServiceConnectionTable
import io.github.yulbax.erkin.service.ServiceEngine
import io.github.yulbax.erkin.service.ServiceLatencyTester
import io.github.yulbax.erkin.service.ServiceGeoDataStore
import io.github.yulbax.erkin.service.ServiceRuleListStore
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.vpn.BackgroundRefresher
import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.vpn.RuleDownloads
import io.github.yulbax.erkin.vpn.StoredRuleDownloads
import io.github.yulbax.erkin.service.ServiceSiteTester
import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import io.github.yulbax.erkin.ui.platform.appsCanBypass
import androidx.room.Room
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.ProcessInstalledApps
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.byedpi.ByeDpiHistory
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.TestNetwork
import io.github.yulbax.erkin.vpn.core.TestNetworkSource
import io.github.yulbax.erkin.data.server.DeviceIdentityFiles
import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.HttpSubscriptionServerSource
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.SubscriptionServerSource
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.update.UpdateChecker
import io.github.yulbax.erkin.update.UpdateDownloader
import io.github.yulbax.erkin.update.UpdatePlatform
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.DiagnosticsSource
import io.github.yulbax.erkin.util.FileAppLog
import io.github.yulbax.erkin.util.LogSource
import io.github.yulbax.erkin.util.VersionInfo
import io.github.yulbax.erkin.util.VpnLauncher
import io.github.yulbax.erkin.vpn.CiadpiProcess
import io.github.yulbax.erkin.vpn.ByeDpiSiteCheck
import io.github.yulbax.erkin.vpn.ByeDpiStrategyRunner
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.ProbeUrls
import io.github.yulbax.erkin.vpn.ServerChecks
import io.github.yulbax.erkin.vpn.ServerLatencyProbe
import io.github.yulbax.erkin.vpn.connections.ConnectionMonitor
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.VpnController
import io.github.yulbax.erkin.vpn.VpnSessionFactory
import io.github.yulbax.erkin.vpn.VpnSessionStore
import io.github.yulbax.erkin.vpn.VpnStateRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.io.files.Path
import org.koin.dsl.module
import java.util.Locale

val desktopModule = module {
    includes(platformModule)
    single { FileAppLog(Path(DesktopPaths.logFile.path)) { level, tag, text -> println("${level.symbol}/$tag: $text") } }
    single<AppLog> { get<FileAppLog>() }

    single {
        val system = get<DesktopSystem>()
        PlatformChannels(system.newAppsChannel, inherits = system.desktopOs.inheritsChannels)
    }
    single { AppDatabase.build(Room.databaseBuilder<AppDatabase>(name = DesktopPaths.database.absolutePath), appsCanBypass, get()) }
    single { get<AppDatabase>().settingsDao() }
    single { get<AppDatabase>().serverDao() }
    single { SettingsRepository(get(), get()) }
    single { ByeDpiHistory(get(), get()) }
    single { TestNetworkSource.fixed(TestNetwork.Unknown) }
    single { CatalogStore(Path(DesktopPaths.dataDir.path, CatalogStore.DIRECTORY), get(), get()) }
    single { ByeDpiSiteLists(get(), { Locale.getDefault().language }, get<CatalogStore>().catalog) }
    single { ByeDpiSiteCheck(ServiceSiteTester(get<DesktopService>()), get<ByeDpiSiteLists>()::active) }
    single {
        val log = get<AppLog>()
        ByeDpiStrategyRunner(
            newProcess = {
                CiadpiProcess(DesktopPaths.ciadpi, get<ServiceHost>().protectSocket.absolutePath, log, get<DesktopSystem>().ciadpiUnsupportedOptions)
            },
            siteCheck = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            log = log
        )
    }
    single { DownloadRoute() }
    single {
        DeviceIdentityFiles.source(
            Path(DesktopPaths.dataDir.path),
            os = get<DesktopSystem>().deviceOsName,
            osVersion = System.getProperty("os.version").orEmpty(),
            model = System.getProperty("os.name").orEmpty()
        )
    }
    single<SubscriptionServerSource> { HttpSubscriptionServerSource(get(), get<DeviceIdentitySource>()::current) }
    single { ServerRepository(get(), get(), get(), get()) }
    single { ProfileRepository(get(), get()) }
    single { ConfigBackupRepository(get(), get(), get(), get(), get(), appsCanBypass) }
    single { RoutingRuleRepository(get()) }
    single { DueSubscriptionRefresher(get(), get(), get()) }
    single<VpnSessionStore> { RoomVpnSessionStore(get(), get(), get(), get(), get(), get()) }

    single { VpnStateRepository() }
    single { IncomingServers() }
    single { StoredDataCache(get(), get(), get(), get()) }
    single { VpnCommandBus() }
    single<DiagnosticsSource> { DesktopDiagnostics(get(), get(), get(), get()) }
    single<DesktopService> {
        val host = get<ServiceHost>()
        if (host.runsServiceItself) {
            DesktopService.Portable(
                command = host.serviceCommand,
                workDir = DesktopPaths.coreDir,
                protectSocket = host.protectSocket,
                installedSocket = DesktopPaths.serviceSocket,
                log = get()
            )
        } else {
            DesktopService.Installed(socket = DesktopPaths.serviceSocket, host = host, log = get())
        }
    }
    single<VersionInfo> { DesktopVersionInfo(get()) }
    single { RuleListDatabase(desktopRuleListStore(get()), get<AppDatabase>().ruleListDao(), get()) }
    single { GeoDatabase(desktopGeoDataStore(get()), get<AppDatabase>().geoBaseDao(), get()) }
    single<RuleDownloads> { StoredRuleDownloads(get(), get(), get()) }
    single { CatalogLibrary(get(), get<CatalogStore>().catalog, get(), get()) }
    single { BackgroundRefresher(get(), get(), get(), get(), get(), get(), get(), get()) }
    single { ServerLatencyProbe(get(), { get<VpnStateRepository>().stats.value.byeDpiPort }, ServiceLatencyTester(get<DesktopService>())) }
    single { ConnectionMonitor(ServiceConnectionTable(get<DesktopService>()), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    single<InstalledAppsSource>(createdAtStart = true) {
        ProcessInstalledApps(
            profiles = get(),
            own = DesktopPaths.ownApp,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            hostProcesses = { ruled -> get<DesktopService>().running()?.processes(ruled).orEmpty() },
            programs = get<DesktopPrograms>()
        )
    }

    single { ProbeResults() }
    single { ServerChecks(get(), get(), get()) }
    single { VpnSessionFactory(get(), get(), get(), get(), get<ByeDpiSiteCheck>(), get(), get()) }
    single {
        val log = get<AppLog>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val sessions = get<VpnSessionFactory>()
        val service = get<DesktopService>()
        VpnController(scope, get(), get(), DesktopHost, log) { controller ->
            sessions.create(
                controller = controller,
                scope = scope,
                engine = ServiceEngine(
                    service = service,
                    directProcesses = listOf(DesktopPaths.ciadpi.name),
                    desktopOs = get<DesktopSystem>().desktopOs,
                    systemDns = get<SystemDnsSource>()::detect,
                    listener = controller,
                    log = log
                ),
                byeDpi = CiadpiProcess(
                    DesktopPaths.ciadpi,
                    get<ServiceHost>().protectSocket.absolutePath,
                    log.of(LogSource.BYEDPI),
                    get<DesktopSystem>().ciadpiUnsupportedOptions
                ),
                byeDpiHealthProbeUrl = ProbeUrls.BYEDPI,
                ownPackage = DesktopPaths.ownExecutable.orEmpty()
            )
        }
    }
    single<VpnLauncher> { DesktopVpnLauncher(get()) }
    single { UpdateChecker(get(), get<UpdatePlatform>(), get()) }
    single { UpdateDownloader(get()) }
    single<UpdatePlatform> { DesktopUpdatePlatform(get(), get()) }
}

private fun desktopGeoDataStore(service: DesktopService) = ServiceGeoDataStore(
    service = service,
    staging = Path(DesktopPaths.dataDir.path, GEO_STAGING_DIR),
    modifiedAt = { path -> File(path.toString()).takeIf(File::isFile)?.lastModified() }
)

private const val GEO_STAGING_DIR = "geodata"

private fun desktopRuleListStore(service: DesktopService) = ServiceRuleListStore(
    service = service,
    staging = Path(DesktopPaths.dataDir.path, RuleLists.DIRECTORY),
    modifiedAt = { path -> File(path.toString()).takeIf(File::isFile)?.lastModified() }
)
