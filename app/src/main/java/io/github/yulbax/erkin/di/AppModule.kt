package io.github.yulbax.erkin.di

import io.github.yulbax.erkin.ui.platform.platformNewAppsConnectionType
import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import android.content.Context
import androidx.room.Room
import io.github.yulbax.erkin.data.AppDao
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.SettingsDao
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.byedpi.ByeDpiHistory
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.profile.ProfileDao
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.update.UpdateChecker
import io.github.yulbax.erkin.update.UpdatePlatform
import io.github.yulbax.erkin.vpn.mihomo.AndroidRuleListStore
import io.github.yulbax.erkin.update.UpdateDownloader
import io.github.yulbax.erkin.util.AndroidDeviceIdentity
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.VersionInfo
import io.github.yulbax.erkin.data.profile.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.SubscriptionProfileSource
import io.github.yulbax.erkin.data.profile.DeviceIdentitySource
import io.github.yulbax.erkin.data.profile.HttpSubscriptionProfileSource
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
    fun profileDao(database: AppDatabase): ProfileDao = database.profileDao()

    @Single
    fun settingsRepository(database: AppDatabase, settingsDao: SettingsDao): SettingsRepository =
        SettingsRepository(database, settingsDao)

    @Single
    fun byeDpiHistory(database: AppDatabase, settingsRepository: SettingsRepository): ByeDpiHistory =
        ByeDpiHistory(database, settingsRepository)

    @Single
    fun testNetworkSource(context: Context): TestNetworkSource = AndroidTestNetworkSource(context.applicationContext)

    @Single
    fun byeDpiSiteLists(database: AppDatabase): ByeDpiSiteLists = ByeDpiSiteLists(database) { Locale.getDefault().language }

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
    fun profileRepository(
        database: AppDatabase,
        profileDao: ProfileDao,
        subscriptionSource: SubscriptionProfileSource,
        log: AppLog
    ): ProfileRepository = ProfileRepository(database, profileDao, subscriptionSource, log)

    @Single
    fun routingRuleRepository(database: AppDatabase): RoutingRuleRepository = RoutingRuleRepository(database)

    @Single
    fun downloadRoute(): DownloadRoute = DownloadRoute()

    @Single
    fun ruleListDatabase(context: Context, database: AppDatabase, route: DownloadRoute): RuleListDatabase =
        RuleListDatabase(AndroidRuleListStore(context.applicationContext), database.ruleListDao(), route)

    @Single
    fun vpnSessionFactory(
        store: VpnSessionStore,
        stateRepository: VpnStateRepository,
        ruleLists: RuleListDatabase,
        route: DownloadRoute,
        siteCheck: ByeDpiSiteCheck,
        log: AppLog,
        checks: ServerChecks
    ): VpnSessionFactory = VpnSessionFactory(store, stateRepository, ruleLists, route, siteCheck, log, checks)

    @Single
    fun serverChecks(latency: ServerLatencyProbe, results: ProbeResults, log: AppLog): ServerChecks =
        ServerChecks(latency, results, log)

    @Single
    fun probeResults(): ProbeResults = ProbeResults()

    @Single
    fun dueSubscriptionRefresher(profileRepository: ProfileRepository, log: AppLog): DueSubscriptionRefresher =
        DueSubscriptionRefresher(profileRepository, log)

    @Single
    fun vpnSessionStore(
        database: AppDatabase,
        profileRepository: ProfileRepository,
        dueSubscriptions: DueSubscriptionRefresher
    ): VpnSessionStore =
        RoomVpnSessionStore(database, profileRepository, dueSubscriptions, platformNewAppsConnectionType)

    @Single
    fun configBackupRepository(
        database: AppDatabase,
        profileRepository: ProfileRepository,
        siteLists: ByeDpiSiteLists,
        deviceIdentity: DeviceIdentitySource
    ): ConfigBackupRepository = ConfigBackupRepository(database, profileRepository, siteLists, deviceIdentity, appsCanBypass)

    @Single
    fun deviceIdentitySource(context: Context): DeviceIdentitySource = AndroidDeviceIdentity.source(context)

    @Single
    fun subscriptionProfileSource(route: DownloadRoute, device: DeviceIdentitySource): SubscriptionProfileSource =
        HttpSubscriptionProfileSource(route, device::current)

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
    fun storedDataCache(settings: SettingsRepository, apps: AppDao, profiles: ProfileRepository, log: AppLog): StoredDataCache =
        StoredDataCache(settings, apps, profiles, log)
}
