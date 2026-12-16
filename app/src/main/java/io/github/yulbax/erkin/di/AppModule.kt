package io.github.yulbax.erkin.di

import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import android.content.Context
import androidx.room.Room
import io.github.yulbax.erkin.data.AppDao
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.SettingsDao
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.byedpi.ByeDpiHistory
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.server.ServerDao
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.update.UpdateChecker
import io.github.yulbax.erkin.update.UpdatePlatform
import io.github.yulbax.erkin.vpn.mihomo.AndroidRuleListStore
import io.github.yulbax.erkin.vpn.mihomo.AndroidGeoDataStore
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.vpn.BackgroundRefresher
import io.github.yulbax.erkin.vpn.RuleDownloads
import io.github.yulbax.erkin.vpn.StoredRuleDownloads
import io.github.yulbax.erkin.update.UpdateDownloader
import io.github.yulbax.erkin.util.AndroidDeviceIdentity
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.VersionInfo
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.SubscriptionServerSource
import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.HttpSubscriptionServerSource
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.ServerChecks
import io.github.yulbax.erkin.vpn.ServerLatencyProbe
import io.github.yulbax.erkin.vpn.mihomo.MihomoConnectionTable
import io.github.yulbax.erkin.vpn.connections.ConnectionMonitor
import io.github.yulbax.erkin.vpn.mihomo.MihomoLatencyTester
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.VpnSessionFactory
import io.github.yulbax.erkin.vpn.VpnSessionStore
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.ByeDpiRunner
import io.github.yulbax.erkin.vpn.ByeDpiSiteCheck
import io.github.yulbax.erkin.vpn.ByeDpiStrategyRunner
import io.github.yulbax.erkin.vpn.CiadpiProcess
import io.github.yulbax.erkin.vpn.mihomo.MihomoSiteTester
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.io.files.Path
import io.github.yulbax.erkin.vpn.AndroidTestNetworkSource
import io.github.yulbax.erkin.vpn.core.TestNetworkSource
import io.github.yulbax.erkin.ui.platform.appsCanBypass
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Module
import org.koin.core.annotation.Single
import java.util.Locale

@Module
@ComponentScan("io.github.yulbax.erkin")
class AppModule {
    @Single
    fun database(context: Context): AppDatabase = AppDatabase.build(
        Room.databaseBuilder<AppDatabase>(
            context = context.applicationContext,
            name = context.getDatabasePath(AppDatabase.FILE_NAME).absolutePath
        ),
        appsCanBypass = appsCanBypass
    )

    @Single
    fun appDao(database: AppDatabase): AppDao = database.appDao()

    @Single
    fun settingsDao(database: AppDatabase): SettingsDao = database.settingsDao()

    @Single
    fun serverDao(database: AppDatabase): ServerDao = database.serverDao()

    @Single
    fun settingsRepository(database: AppDatabase, settingsDao: SettingsDao): SettingsRepository =
        SettingsRepository(database, settingsDao)

    @Single
    fun profileRepository(database: AppDatabase): ProfileRepository =
        ProfileRepository(database, PlatformChannels(newApps = ConnectionType.VPN, localAppsBypass = true))

    @Single
    fun byeDpiHistory(database: AppDatabase, profiles: ProfileRepository): ByeDpiHistory =
        ByeDpiHistory(database, profiles)

    @Single
    fun testNetworkSource(context: Context): TestNetworkSource = AndroidTestNetworkSource(context.applicationContext)

    @Single
    fun byeDpiSiteLists(database: AppDatabase, catalog: CatalogStore): ByeDpiSiteLists =
        ByeDpiSiteLists(database, { Locale.getDefault().language }, catalog.catalog)

    @Single
    fun catalogStore(context: Context, route: DownloadRoute, log: AppLog): CatalogStore =
        CatalogStore(Path(context.filesDir.path, CatalogStore.DIRECTORY), route, log)

    @Single
    fun catalogLibrary(database: AppDatabase, catalog: CatalogStore, ruleLists: RuleListDatabase, geo: GeoDatabase): CatalogLibrary =
        CatalogLibrary(database, catalog.catalog, ruleLists, geo)

    @Single
    fun byeDpiSiteCheck(context: Context, log: AppLog, siteLists: ByeDpiSiteLists): ByeDpiSiteCheck =
        ByeDpiSiteCheck(MihomoSiteTester(context.applicationContext, log), siteLists::active)

    @Single
    fun byeDpiStrategyRunner(context: Context, siteCheck: ByeDpiSiteCheck, log: AppLog): ByeDpiStrategyRunner {
        val binary = File(context.applicationInfo.nativeLibraryDir, ByeDpiRunner.BINARY_NAME)
        return ByeDpiStrategyRunner(
            newProcess = { CiadpiProcess(binary, null, log) },
            siteCheck = siteCheck,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            log = log
        )
    }

    @Single
    fun serverRepository(
        database: AppDatabase,
        serverDao: ServerDao,
        subscriptionSource: SubscriptionServerSource,
        log: AppLog
    ): ServerRepository = ServerRepository(database, serverDao, subscriptionSource, log)

    @Single
    fun routingRuleRepository(database: AppDatabase): RoutingRuleRepository = RoutingRuleRepository(database)

    @Single
    fun downloadRoute(): DownloadRoute = DownloadRoute()

    @Single
    fun ruleListDatabase(context: Context, database: AppDatabase, route: DownloadRoute): RuleListDatabase =
        RuleListDatabase(AndroidRuleListStore(context.applicationContext), database.ruleListDao(), route)

    @Single
    fun geoDatabase(context: Context, database: AppDatabase, route: DownloadRoute, log: AppLog): GeoDatabase =
        GeoDatabase(AndroidGeoDataStore(context.applicationContext, log), database.geoBaseDao(), route)

    @Single
    fun ruleDownloads(ruleLists: RuleListDatabase, geo: GeoDatabase, log: AppLog): RuleDownloads = StoredRuleDownloads(ruleLists, geo, log)

    @Single
    fun backgroundRefresher(
        subscriptions: DueSubscriptionRefresher,
        servers: ServerRepository,
        ruleLists: RuleListDatabase,
        geo: GeoDatabase,
        catalog: CatalogStore,
        library: CatalogLibrary,
        commands: VpnCommandBus,
        log: AppLog
    ): BackgroundRefresher = BackgroundRefresher(subscriptions, servers, ruleLists, geo, catalog, library, commands, log)

    @Single
    fun vpnSessionFactory(
        store: VpnSessionStore,
        stateRepository: VpnStateRepository,
        downloads: RuleDownloads,
        route: DownloadRoute,
        siteCheck: ByeDpiSiteCheck,
        log: AppLog,
        checks: ServerChecks
    ): VpnSessionFactory = VpnSessionFactory(store, stateRepository, downloads, route, siteCheck, log, checks)

    @Single
    fun serverChecks(latency: ServerLatencyProbe, results: ProbeResults, log: AppLog): ServerChecks =
        ServerChecks(latency, results, log)

    @Single
    fun probeResults(): ProbeResults = ProbeResults()

    @Single
    fun dueSubscriptionRefresher(serverRepository: ServerRepository, settings: SettingsRepository, log: AppLog): DueSubscriptionRefresher =
        DueSubscriptionRefresher(serverRepository, settings, log)

    @Single
    fun vpnSessionStore(
        database: AppDatabase,
        settings: SettingsRepository,
        profiles: ProfileRepository,
        servers: ServerRepository,
        dueSubscriptions: DueSubscriptionRefresher,
        catalog: CatalogStore
    ): VpnSessionStore = RoomVpnSessionStore(database, settings, profiles, servers, dueSubscriptions, catalog)

    @Single
    fun configBackupRepository(
        database: AppDatabase,
        profiles: ProfileRepository,
        serverRepository: ServerRepository,
        siteLists: ByeDpiSiteLists,
        deviceIdentity: DeviceIdentitySource
    ): ConfigBackupRepository = ConfigBackupRepository(database, profiles, serverRepository, siteLists, deviceIdentity, appsCanBypass)

    @Single
    fun deviceIdentitySource(context: Context): DeviceIdentitySource = AndroidDeviceIdentity.source(context)

    @Single
    fun subscriptionServerSource(route: DownloadRoute, device: DeviceIdentitySource): SubscriptionServerSource =
        HttpSubscriptionServerSource(route, device::current)

    @Single
    fun vpnStateRepository(): VpnStateRepository = VpnStateRepository()

    @Single
    fun vpnCommandBus(): VpnCommandBus = VpnCommandBus()

    @Single
    fun updateChecker(versionInfo: VersionInfo, platform: UpdatePlatform, route: DownloadRoute): UpdateChecker =
        UpdateChecker(versionInfo, platform, route)

    @Single
    fun updateDownloader(route: DownloadRoute): UpdateDownloader = UpdateDownloader(route)

    @Single
    fun connectionMonitor(stateRepository: VpnStateRepository, log: AppLog): ConnectionMonitor =
        ConnectionMonitor(MihomoConnectionTable(), stateRepository, log, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Single
    fun serverLatencyProbe(context: Context, store: VpnSessionStore, log: AppLog, states: VpnStateRepository): ServerLatencyProbe =
        ServerLatencyProbe(store, { states.stats.value.byeDpiPort }, MihomoLatencyTester(context.applicationContext, log))

    @Single
    fun incomingServers(): IncomingServers = IncomingServers()

    @Single
    fun storedDataCache(settings: SettingsRepository, profiles: ProfileRepository, servers: ServerRepository, log: AppLog): StoredDataCache =
        StoredDataCache(settings, profiles, servers, log)
}
