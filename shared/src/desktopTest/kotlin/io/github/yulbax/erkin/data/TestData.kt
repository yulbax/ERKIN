package io.github.yulbax.erkin.data

import androidx.room.Room
import io.github.yulbax.erkin.builtInCatalog
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.vpn.DownloadRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.FetchedSubscription
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.SubscriptionServerSource
import io.github.yulbax.erkin.data.server.testDeviceIdentity
import io.github.yulbax.erkin.util.AppLog

internal fun testDatabase(appsCanBypass: Boolean = true): AppDatabase =
    AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass)

internal fun testServers(database: AppDatabase, source: SubscriptionServerSource = OfflineSubscriptions, log: AppLog = testLog) =
    ServerRepository(database, database.serverDao(), source, log)

internal fun testProfiles(database: AppDatabase, platform: PlatformChannels = PlatformChannels(ConnectionType.BYPASS)) =
    ProfileRepository(database, platform)

internal fun testStore(database: AppDatabase, servers: ServerRepository = testServers(database)) = RoomVpnSessionStore(
    database,
    SettingsRepository(database, database.settingsDao()),
    testProfiles(database),
    servers,
    DueSubscriptionRefresher(servers, SettingsRepository(database, database.settingsDao()), testLog),
    CatalogStore(Path(SystemTemporaryDirectory, "erkin-test-catalog-${Random.nextLong()}"), DownloadRoute(), testLog)
)

internal fun testBackups(
    database: AppDatabase,
    profiles: ProfileRepository = testProfiles(database),
    device: DeviceIdentitySource = testDeviceIdentity()
) = ConfigBackupRepository(database, profiles, testServers(database), testSiteLists(database), device, appsCanBypass = true)

internal fun testSiteLists(database: AppDatabase, language: String = "en") =
    ByeDpiSiteLists(database, { language }, MutableStateFlow(builtInCatalog))

internal suspend fun AppDatabase.activeProfile(): Profile = testProfiles(this).active()

internal suspend fun AppDatabase.running(): MainServer = testStore(this).load().main

internal suspend fun AppDatabase.run(server: ServerEntity) = testServers(this).select(activeProfile().id, server)

internal suspend fun AppDatabase.assign(vararg apps: App, profile: ProfileId? = null) =
    testProfiles(this).setChannels(profile ?: activeProfile().id, apps.toList())

internal suspend fun AppDatabase.channelOf(app: String) = activeProfile().channels[app]

internal fun channelsOf(apps: List<App>) = apps.associate { it.packageName to it.channel }

private object OfflineSubscriptions : SubscriptionServerSource {
    override suspend fun fetch(url: String): FetchedSubscription = FetchedSubscription(emptyList())
}

internal val testLog: AppLog = object : AppLog {
    override fun i(tag: String, message: String) = Unit
    override fun w(tag: String, message: String, t: Throwable?) = Unit
    override fun e(tag: String, message: String, t: Throwable?) = Unit
}
