package io.github.yulbax.erkin.ui

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.ui.viewmodel.RulesViewModel
import io.github.yulbax.erkin.ui.screens.rules.RuleDialog
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.data.Palette
import io.github.yulbax.erkin.data.geo.GeoBaseEntity
import io.github.yulbax.erkin.data.rules.RoutingRuleRepository
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoDataStore
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.vpn.PendingRule
import io.github.yulbax.erkin.data.rules.RuleListEntity
import io.github.yulbax.erkin.rulelist.InstalledSet
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.rulelist.RuleListFailure
import io.github.yulbax.erkin.rulelist.RuleListStore
import io.github.yulbax.erkin.ui.screens.rules.RuleSets
import io.github.yulbax.erkin.ui.screens.rules.Rules
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleSetFormat
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleTarget
import java.nio.file.Files
import kotlinx.io.files.Path
import androidx.compose.runtime.Composable
import org.koin.compose.viewmodel.koinViewModel
import org.junit.Assert.assertEquals
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import io.github.yulbax.erkin.ui.viewmodel.AppsViewModel
import androidx.compose.runtime.remember
import io.github.yulbax.erkin.ui.viewmodel.AppScope
import io.github.yulbax.erkin.ui.viewmodel.AppFilter
import io.github.yulbax.erkin.ui.viewmodel.AppsMode
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.ConfigBackupRepository
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.RoomVpnSessionStore
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.ui.screens.profiles.Profiles
import io.github.yulbax.erkin.data.byedpi.ByeDpiHistory
import io.github.yulbax.erkin.vpn.core.TestNetwork
import io.github.yulbax.erkin.vpn.core.TestNetworkSource
import io.github.yulbax.erkin.data.server.AddTarget
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.ui.screens.erkin.GroupActions
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheet
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheetMode
import io.github.yulbax.erkin.ui.screens.erkin.ServerBulkActions
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.data.server.ServerTree
import io.github.yulbax.erkin.ui.screens.erkin.MoveToGroupDialog
import io.github.yulbax.erkin.ui.screens.erkin.ServerActions
import io.github.yulbax.erkin.ui.screens.erkin.ServerRow
import io.github.yulbax.erkin.data.server.ServerNode
import kotlinx.coroutines.CompletableDeferred
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.FetchedSubscription
import io.github.yulbax.erkin.data.server.DeviceIdentity
import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.HwidStore
import io.github.yulbax.erkin.data.server.SubscriptionServerSource
import io.github.yulbax.erkin.ui.components.UpdatePrompt
import io.github.yulbax.erkin.ui.di.uiModule
import io.github.yulbax.erkin.ui.screens.About
import io.github.yulbax.erkin.ui.screens.License
import io.github.yulbax.erkin.ui.screens.Logs
import io.github.yulbax.erkin.ui.screens.Support
import io.github.yulbax.erkin.ui.screens.MainScreen
import io.github.yulbax.erkin.ui.screens.apps.Apps
import io.github.yulbax.erkin.ui.screens.byedpi.ByeDpi
import io.github.yulbax.erkin.ui.screens.settings.Settings
import io.github.yulbax.erkin.ui.theme.ERKINTheme
import io.github.yulbax.erkin.ui.viewmodel.UpdateViewModel
import io.github.yulbax.erkin.update.AppRelease
import io.github.yulbax.erkin.update.AppVersion
import io.github.yulbax.erkin.update.ReleaseAsset
import io.github.yulbax.erkin.update.UpdateChecker
import io.github.yulbax.erkin.update.UpdateDownloader
import io.github.yulbax.erkin.update.UpdatePlatform
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.DiagnosticsSource
import io.github.yulbax.erkin.util.LogFeed
import io.github.yulbax.erkin.util.VersionInfo
import io.github.yulbax.erkin.util.VpnLauncher
import io.github.yulbax.erkin.vpn.ByeDpiSiteCheck
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.github.yulbax.erkin.vpn.ByeDpiStrategyRunner
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.ServerChecks
import io.github.yulbax.erkin.vpn.ServerLatencyProbe
import io.github.yulbax.erkin.vpn.VpnCommandBus
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.ExitCountry
import io.github.yulbax.erkin.vpn.NetworkOwner
import io.github.yulbax.erkin.vpn.core.ProbeFailure
import io.github.yulbax.erkin.vpn.core.ProbeResult
import io.github.yulbax.erkin.ui.screens.erkin.VpnServersSheet
import io.github.yulbax.erkin.ui.screens.connections.Connections
import io.github.yulbax.erkin.ui.screens.connections.AppConnections
import io.github.yulbax.erkin.vpn.VpnState
import io.github.yulbax.erkin.vpn.connections.ConnectionLedger
import io.github.yulbax.erkin.vpn.connections.ConnectionMonitor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import io.github.yulbax.erkin.ui.screens.docs.DocArticle
import io.github.yulbax.erkin.ui.screens.docs.DocPage
import io.github.yulbax.erkin.ui.screens.docs.Docs
import io.github.yulbax.erkin.vpn.SiteResult
import java.util.Locale
import io.github.yulbax.erkin.data.server.SubscriptionRule
import io.github.yulbax.erkin.data.server.SubscriptionRules
import io.github.yulbax.erkin.data.server.SubscriptionTarget
import io.github.yulbax.erkin.ui.screens.erkin.SubscriptionDetailsDialog
import io.github.yulbax.erkin.ui.screens.erkin.subscriptionDetails
import org.junit.Assume.assumeTrue
import io.github.yulbax.erkin.ui.screens.docs.WRITTEN_DOC_LANGUAGES
import java.awt.ComponentOrientation
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.Surface

class DesktopRenderTest {
    private lateinit var database: AppDatabase
    private val outputDir = File("build/screenshots").apply { mkdirs() }

    @Before
    fun setUp() {
        database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        val installedApps = listOf(
            InstalledApp("telegram.exe", "Telegram", isSystemApp = false, isLaunchable = true),
            InstalledApp("chrome.exe", "Google Chrome", isSystemApp = false, isLaunchable = true),
            InstalledApp("discord.exe", "Discord", isSystemApp = false, isLaunchable = true)
        )
        startKoin {
            modules(
                module {
                    single { database }
                    single { database.settingsDao() }
                    single { database.serverDao() }
                    single { SettingsRepository(get(), get()) }
                    single { ByeDpiHistory(get(), get()) }
                    single { ByeDpiSiteLists(get(), { "en" }, get<CatalogStore>().catalog) }
                    single { TestNetworkSource.fixed(TestNetwork.Wifi) }
                    single {
                        ByeDpiStrategyRunner(
                            newProcess = { error("no ciadpi in render tests") },
                            siteCheck = ByeDpiSiteCheck({ _, _, _, _, _ -> emptyMap() }) { emptyList() },
                            scope = CoroutineScope(SupervisorJob()),
                            log = SilentLog
                        )
                    }
                    single<SubscriptionServerSource> { NoSubscriptions }
                    single { DeviceIdentitySource(DeviceIdentity("9774d56d682e549c", "Linux", "6", ""), NoStoredHwid) }
                    single { ServerRepository(get(), get(), get(), get()) }
                    single { ProfileRepository(get(), PlatformChannels(ConnectionType.DIRECT)) }
                    single { DueSubscriptionRefresher(get(), get(), get()) }
                    single { GeoDatabase(TestGeoStore, get<AppDatabase>().geoBaseDao()) }
                    single { ConfigBackupRepository(get(), get(), get(), get(), get(), appsCanBypass = true) }
                    single { ServerLatencyProbe(RoomVpnSessionStore(get(), get(), get(), get(), get(), get())) { _, _, _, _, _, _ -> "{}" } }
                    single { ProbeResults() }
                    single { ServerChecks(get(), get(), get()) }
                    single { VpnStateRepository() }
                    single { IncomingServers() }
                    single { StoredDataCache(get(), get(), get(), get()) }
                    single { VpnCommandBus() }
                    single<VpnLauncher> { VpnLauncher { } }
                    single<AppLog> { SilentLog }
                    single<DiagnosticsSource> {
                        object : DiagnosticsSource {
                            override val feed = object : LogFeed {
                                override val entries = MutableStateFlow(
                                    List(40) { "[app] 10-17 16:01:47.924 I/VpnSession: line $it" } +
                                        "[core] 10-17 16:01:53.105 W: [TCP] dial DIRECT 172.19.0.1:54990 --> 172.19.0.2:853 error: i/o timeout" +
                                        "[byedpi] 10-17 16:01:48.607 I/ByeDpiRunner: byedpi started on port 34487"
                                )
                            }
                            override suspend fun collect() = "=== ERKIN diagnostics ===\n" + "line\n".repeat(400)
                            override suspend fun clear() = Unit
                        }
                    }
                    single<VersionInfo> { FakeVersionInfo }
                    single<InstalledAppsSource> { FakeInstalledApps(installedApps) }
                    single { UpdateChecker(get(), NoUpdatePlatform) { emptyList() } }
                    single { UpdateDownloader() }
                    single<UpdatePlatform> { NoUpdatePlatform }
                    single { RoutingRuleRepository(get()) }
                    single { RuleListDatabase(ruleLists, database.ruleListDao()) }
                    single { CatalogStore(Path(ruleLists.dir.path), DownloadRoute(), get()) }
                    single { CatalogLibrary(get(), get<CatalogStore>().catalog, get(), get()) }
                    single { ConnectionMonitor({ CONNECTION_TABLE }, get(), SilentLog, CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
                },
                uiModule
            )
        }
        runBlocking {
            get<ProfileRepository>().setChannels(
                active(),
                listOf(
                    App("telegram.exe", "Telegram", false, ConnectionType.VPN),
                    App("discord.exe", "Discord", false, ConnectionType.BYEDPI),
                    App("chrome.exe", "Google Chrome", false, ConnectionType.BLOCK)
                )
            )
            get<ServerRepository>().add("vless://id@example.com:443?security=tls#Amsterdam", null, AddTarget.Main(""))
            get<ServerRepository>().add("trojan://pass@example.org:443#Frankfurt", null, AddTarget.Main(""))
            val ads = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/multi-onlydomains.txt"
            val custom = "https://example.com/lists/blocked.txt"
            database.ruleListDao().upsert(RuleListEntity(ads, title = "HaGeZi's Multi NORMAL", entries = 164947))
            database.ruleListDao().upsert(RuleListEntity(custom, failure = RuleListFailure.NOT_A_LIST.wire))
            File(ruleLists.dir, RuleLists.fileName(ads, RuleSetKind.DOMAIN)).writeText("")
            val rules = get<RoutingRuleRepository>()
            rules.add(active(), RoutingRule(listOf(RuleCondition(RuleMatch.RULE_SET, ads)), RuleTarget.BLOCK))
            rules.add(active(), RoutingRule(listOf(RuleCondition(RuleMatch.COUNTRY, "RU")), RuleTarget.DIRECT))
            rules.add(active(), RoutingRule(listOf(RuleCondition(RuleMatch.RULE_SET, custom)), RuleTarget.VPN))
            rules.add(active(), RoutingRule(listOf(RuleCondition(RuleMatch.DOMAIN_SUFFIX, "example.org")), RuleTarget.BYEDPI))
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        database.close()
        ruleLists.dir.deleteRecursively()
    }

    @Test
    fun rendersEveryScreenOnDesktop() {
        render("main", width = 420, height = 860) { MainScreen() }
        render("main-wide", width = 960, height = 700) { MainScreen() }
        render("main-menu-one-column", width = 680, height = 780) { MainScreen() }
        render("main-tv", width = 960, height = 540, dark = true) { MainScreen() }
        render("main-phone-landscape", width = 860, height = 365) { MainScreen() }
        render("apps", width = 420, height = 860) { Apps() }
        render("byedpi", width = 420, height = 860) { ByeDpi() }
        render("settings", width = 420, height = 1400) { Settings() }
        render("logs", width = 420, height = 600) { Logs() }
        render("rules", width = 420, height = 860) { Rules(onOpenRuleSets = {}) }
        render("rule-sets", width = 420, height = 1900) { RuleSets() }
        render("about", width = 420, height = 600) { About() }
        render("license", width = 420, height = 600) { License() }
        render("support", width = 420, height = 400) { Support() }
        render("docs", width = 420, height = 600) { Docs(onOpen = {}) }
        render("doc-byedpi", width = 420, height = 2000) { DocPage(DocArticle.BYEDPI) }
        render("doc-channels", width = 420, height = 1400) { DocPage(DocArticle.CHANNELS) }
        render("doc-rules", width = 420, height = 1400) { DocPage(DocArticle.RULES) }
        render("doc-balancer", width = 420, height = 1400) { DocPage(DocArticle.BALANCER) }
    }

    @Test
    fun rendersRulesWithSeveralConditions() {
        val blocked = "https://example.com/lists/blocked.txt"
        val preset = { id: String -> RuleCondition(RuleMatch.CATALOG, id) }
        val services = RoutingRule(listOf("chatgpt", "claude", "gemini", "instagram-facebook", "telegram").map(preset), RuleTarget.VPN)
        val domains = RoutingRule(List(12) { RuleCondition(RuleMatch.DOMAIN_SUFFIX, "site$it.example") }, RuleTarget.BYEDPI)
        val broken = RoutingRule(listOf(preset("spotify"), RuleCondition(RuleMatch.RULE_SET, blocked), RuleCondition(RuleMatch.COUNTRY, "NL")), RuleTarget.VPN)
        runBlocking {
            get<SettingsRepository>().update { it.copy(rulesHintSeen = true) }
            listOf(services, domains, broken).forEach { get<RoutingRuleRepository>().add(active(), it) }
        }
        render("rules-many", width = 411, height = 891, dark = true) { Surface { Rules(onOpenRuleSets = {}) } }
        val dialog = @Composable { rule: RoutingRule ->
            val rules = koinViewModel<RulesViewModel>()
            val ruleSets by rules.listStates.collectAsStateWithLifecycle()
            val choices by rules.serverChoices.collectAsStateWithLifecycle()
            RuleDialog(rule, ruleSets, emptyList(), rules.presets, choices, emptyList(), rules.appSearch, rules.geo, {}, {}, {}, {})
        }
        render("rule-many-edit", width = 411, height = 891, dark = true) { dialog(services) }
        render("rule-many-long", width = 411, height = 891, dark = true) { dialog(domains) }
        render("rule-many-broken", width = 411, height = 891, dark = true) { dialog(broken) }
    }

    @Test
    fun rendersProfiles() {
        val profiles = get<ProfileRepository>()
        runBlocking {
            requireNotNull(profiles.create(active(), "Work"))
            requireNotNull(profiles.create(active(), "A trip with a name that is far too long for one line of a list"))
        }
        render("profiles", width = 420, height = 860) { Surface { Profiles() } }
        render("profiles-dark", width = 420, height = 860, dark = true) { Surface { Profiles() } }
        render("profiles-wide", width = 1100, height = 700) { Surface { Profiles() } }
        render("profiles-landscape", width = 780, height = 300) { Surface { Profiles() } }
        render("profiles-small", width = 360, height = 560, fontScale = 1.3f) { Surface { Profiles() } }
        render("profiles-large-font", width = 411, height = 780, fontScale = 2f) { Surface { Profiles() } }
        render("profiles-split-screen", width = 411, height = 360) { Surface { Profiles() } }
        render("profiles-wide-large-font", width = 900, height = 420, fontScale = 2f) { Surface { Profiles() } }
    }

    @Test
    fun rendersEveryPalette() {
        get<VpnStateRepository>().update(VpnState.Connected(80))
        val updates = foundUpdates()
        Palette.entries.forEach { palette ->
            render("palette-${palette.wire}-dark", width = 420, height = 860, dark = true, palette = palette) { MainScreen(updates = updates) }
            render("palette-${palette.wire}-light", width = 420, height = 860, palette = palette) { MainScreen(updates = updates) }
        }
        render("palette-catppuccin-settings-dark", width = 420, height = 860, dark = true, palette = Palette.CATPPUCCIN) { Settings() }
    }

    @Test
    fun rendersTheRulesLoadingStates() {
        val repository = get<VpnStateRepository>()
        repository.update(VpnState.LoadingRules())
        repository.updateStats { it.copy(loadingRules = true, rulesProgress = 0.4f) }
        render("connection-loading-rules", width = 420, height = 860) { MainScreen() }
        repository.update(VpnState.LoadingRules(listOf(PendingRule.Country("RU"), PendingRule.RuleList("https://example.com/ads.txt"), PendingRule.Subscription("Home"))))
        render("connection-rules-failed", width = 420, height = 860) { MainScreen() }
        repository.update(VpnState.Connected(80))
        render("connection-connected-loading-rules", width = 420, height = 860) { MainScreen() }
    }

    @Test
    fun rendersTheGeoBases() {
        runBlocking {
            val dao = database.geoBaseDao()
            dao.upsert(GeoBaseEntity(GeoBase.SITE.wire, codes = "ru,us,cn", bytes = 5_400_000))
            dao.upsert(GeoBaseEntity(GeoBase.IP.wire, codes = "ru,us,cn", bytes = 3_900_000))
            dao.upsert(GeoBaseEntity(GeoBase.ASN.wire, failure = RuleListFailure.DOWNLOAD.wire, failureDetail = "timeout"))
        }
        render("rule-sets-geo", width = 420, height = 1900) { RuleSets() }
    }

    @Test
    fun rendersConnectionsOfTheSession() {
        get<VpnStateRepository>().update(VpnState.Connected(80))
        runBlocking { get<RoutingRuleRepository>().add(active(), RoutingRule(listOf(RuleCondition(RuleMatch.DOMAIN_SUFFIX, "googlevideo.com")), RuleTarget.BYEDPI, app = "chrome.exe")) }
        render("rules-with-app", width = 420, height = 700) { Surface { Rules(onOpenRuleSets = {}) } }
        render("connections", width = 420, height = 600) { Surface { Connections(onOpenApp = {}) } }
        render("connection-app", width = 420, height = 860) { Surface { AppConnections("chrome.exe") } }
        render("connection-app-dark", width = 420, height = 860, dark = true) { Surface { AppConnections("chrome.exe") } }
        render("connection-service", width = 420, height = 600, dark = true) { Surface { AppConnections(ConnectionLedger.SERVICE_APP) } }
    }

    @Test
    fun rendersTheVpnServersInUse() {
        val servers = get<ServerRepository>()
        val states = get<VpnStateRepository>()
        val results = get<ProbeResults>()
        val stored = runBlocking {
            servers.add("hysteria2://pass@example.net:443#Helsinki", null, AddTarget.Main(""))
            servers.servers.first()
        }
        val (main, trojan, helsinki) = listOf("Amsterdam", "Frankfurt", "Helsinki").map { name -> stored.single { it.name == name } }
        runBlocking {
            get<ProfileRepository>().setChannels(
                active(),
                listOf(
                    App("telegram.exe", "Telegram", false, ConnectionType.VPN, serverId = trojan.id),
                    App("discord.exe", "Discord", false, ConnectionType.VPN, serverId = trojan.id),
                    App("chrome.exe", "Google Chrome", false, ConnectionType.VPN)
                )
            )
            get<RoutingRuleRepository>().add(active(), RoutingRule(listOf(RuleCondition(RuleMatch.DOMAIN_SUFFIX, "example.net")), RuleTarget.VPN, helsinki.id))
        }
        results.update {
            mapOf(
                main.id to ProbeResult.Answered(86),
                trojan.id to ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT),
                helsinki.id to ProbeResult.Answered(132)
            )
        }
        states.update(VpnState.Connected(86))
        states.updateStats { it.copy(vpnActive = true, vpnUp = true, vpnLatencyMs = 86, vpnCountry = ExitCountry.Known("NL", "203.0.113.47", NetworkOwner("Example Hosting B.V.", "64500")), unreachableServers = setOf(trojan.id)) }
        for (dark in listOf(true, false)) {
            val theme = if (dark) "dark" else "light"
            render("vpn-server-down-$theme", width = 411, height = 860, dark = dark) { MainScreen() }
            render("vpn-servers-$theme", width = 411, height = 860, dark = dark) { VpnServersSheet(koinViewModel(), onDismiss = {}, onOpenApp = {}) }
        }
        states.updateStats { it.copy(vpnUp = false, vpnCountry = ExitCountry.Pending) }
        render("vpn-servers-exit-pending", width = 411, height = 860, dark = true) { VpnServersSheet(koinViewModel(), onDismiss = {}, onOpenApp = {}) }
        states.updateStats { it.copy(vpnUp = true, vpnCountry = ExitCountry.Known("DE", "2001:db8:85a3:1234:5678:8a2e:370:7334")) }
        render("vpn-servers-exit-ipv6", width = 411, height = 860, dark = true) { VpnServersSheet(koinViewModel(), onDismiss = {}, onOpenApp = {}) }
        render("vpn-servers-landscape", width = 891, height = 411) { VpnServersSheet(koinViewModel(), onDismiss = {}, onOpenApp = {}) }
    }

    @Test
    fun rendersServerGroups() {
        val repository = get<ServerRepository>()
        val group = runBlocking {
            val links = listOf("Riga", "Oslo", "Tallinn").joinToString("\n") { "vless://id@${it.lowercase()}.example:443?security=tls#$it" }
            repository.add(links, null, AddTarget.Main("Group 1"))
            val stored = repository.groups.first().single { it.kind == GroupKind.Local }
            val members = repository.servers.first().filter { it.groupId == stored.id }
            ServerNode.Group(stored.id, stored.kind, stored.displayName, null, members, rememberedId = null)
        }
        val actions = GroupActions(
            refreshing = emptySet(), waitingLists = emptySet(), onOpen = {}, onTest = { CompletableDeferred(null) }, onStopTest = {}, onRefresh = {},
            onAdd = {}, onEdit = {}, onShare = {}, onUngroup = {}, onDelete = {}, onRulesEnabled = { _, _ -> }
        )
        render("server-groups", width = 420, height = 860) { MainScreen() }
        render("server-group-sheet", width = 420, height = 700) {
            val choices = ServerChoices(ServerTree(group.members, mapOf(group.id to runBlocking { repository.groups.first().single { it.id == group.id } })))
            ServerSheet(ServerFolder.Group(group.id), choices, ServerSheetMode.Manage(actions, ServerBulkActions({ _, _ -> }, {}, {}, { _, _ -> }, { false }, {})) { node, _, _, _ ->
                ServerRow(node.server, isSelected = false, ServerActions({}, {}, null, {}, {}), onSelect = {}, onLongClick = {})
            }, onDismiss = {})
        }
        render("move-to-group", width = 420, height = 600) { MoveToGroupDialog(listOf(group), onDismiss = {}, onNewGroup = {}, onGroup = {}) }
    }

    @Test
    fun rendersASubscriptionCardThatFitsTheSheet() {
        val repository = get<ServerRepository>()
        val (members, stored) = runBlocking {
            val links = List(20) { "vless://id@s$it.example:443?security=tls#Server%20$it" }.joinToString("\n")
            repository.add(links, null, AddTarget.Main("Demo VPN"))
            val group = repository.groups.first().single { it.kind == GroupKind.Local }
            repository.servers.first().filter { it.groupId == group.id } to group
        }
        val now = System.currentTimeMillis()
        val rules = SubscriptionRules(
            rules = List(24) { SubscriptionRule("DOMAIN-SUFFIX,site$it.example", emptyList(), SubscriptionTarget.VPN) },
            providers = emptyList(),
            skipped = emptyList()
        )
        val subscription = stored.copy(
            url = "https://sub.example/demo",
            name = "Demo VPN",
            upload = 4L shl 30,
            download = 80L shl 30,
            total = 0,
            expire = now / 1000 + 22 * 86_400,
            supportUrl = "https://t.me/demo_support",
            pageUrl = "https://demo.example/account",
            announce = "Renew before January 1 and get a month for free",
            updateHours = 3,
            rules = rules.encode(),
            updatedAt = now - 2 * 3_600_000
        )
        val actions = GroupActions(
            refreshing = emptySet(), waitingLists = emptySet(), onOpen = {}, onTest = { CompletableDeferred(null) }, onStopTest = {}, onRefresh = {},
            onAdd = {}, onEdit = {}, onShare = {}, onUngroup = {}, onDelete = {}, onRulesEnabled = { _, _ -> }
        )
        val choices = ServerChoices(ServerTree(members, mapOf(subscription.id to subscription)))
        val sheet: @Composable () -> Unit = {
            ServerSheet(ServerFolder.Group(subscription.id), choices, ServerSheetMode.Manage(actions, ServerBulkActions({ _, _ -> }, {}, {}, { _, _ -> }, { false }, {})) { node, _, _, _ ->
                ServerRow(node.server, isSelected = false, ServerActions({}, {}, null, {}, {}), onSelect = {}, onLongClick = {})
            }, onDismiss = {})
        }
        val dialog: @Composable () -> Unit = {
            val node = checkNotNull(choices.tree.group(subscription.id))
            subscriptionDetails(node, actions)?.let { SubscriptionDetailsDialog(it) {} }
        }
        render("subscription-card-portrait", width = 411, height = 891) { sheet() }
        render("subscription-card-landscape", width = 891, height = 411) { sheet() }
        render("subscription-details-landscape", width = 891, height = 411) {
            sheet()
            dialog()
        }
    }

    @Test
    fun rendersAppsInSelectionMode() {
        listOf("apps-selecting" to 420, "apps-selecting-narrow" to 360).forEach { (name, width) ->
            render(name, width = width, height = 600) {
                val viewModel = koinViewModel<AppsViewModel>()
                LaunchedEffect(Unit) { viewModel.startSelecting("discord.exe") }
                Apps(viewModel)
            }
        }
    }

    @Test
    fun rendersEveryAppOnLinux() {
        val linux = ProfileRepository(database, PlatformChannels(ConnectionType.DIRECT, inherits = true))
        runBlocking {
            linux.setChannels(linux.active().id, listOf(App("/usr/bin/bash", "bash", false, ConnectionType.VPN, path = "/usr/bin/bash")))
        }
        val source = LinuxPrograms(
            listed = listOf(
                InstalledApp("org.mozilla.firefox", "Firefox", isSystemApp = false, isLaunchable = true),
                InstalledApp("/usr/bin/bash", "bash", isSystemApp = false, isLaunchable = true, path = "/usr/bin/bash")
            ),
            path = listOf("awk", "bash", "curl", "git", "ssh", "wget").map { InstalledApp("/usr/bin/$it", it, isSystemApp = false, isLaunchable = true, path = "/usr/bin/$it") }
        )
        listOf(AppScope.MAIN, AppScope.EVERYTHING).forEach { scope ->
            render("apps-linux-${scope.name.lowercase()}", width = 420, height = 520) {
                val viewModel = remember { AppsViewModel(source, get(), linux, get(), get(), get()) }
                LaunchedEffect(Unit) { viewModel.selectScope(scope) }
                Apps(viewModel)
            }
        }
    }

    @Test
    fun pickingAServerForASingleSelectedAppEndsSelection() = runBlocking {
        val viewModel = AppsViewModel(get(), get(), get(), get(), get(), get())
        val server = get<ServerRepository>().servers.first().first()
        val collector = launch(Dispatchers.Main) { viewModel.visibleApps.collect {} }
        viewModel.visibleApps.first { it.isNotEmpty() }
        viewModel.startSelecting("discord.exe")

        val before = requireNotNull(viewModel.setServerForSelection(server.id))

        assertEquals(listOf("discord.exe"), before.apps.map { it.packageName })
        assertEquals(AppsMode.Browsing, viewModel.mode.value)
        val stored = get<ProfileRepository>().active.mapNotNull { it.channels["discord.exe"] }.first { it.serverId == server.id }
        assertEquals(ConnectionType.VPN, stored.type)
        collector.cancel()
    }

    @Test
    fun undoRestoresTheChannelInTheProfileItWasChangedIn() = runBlocking {
        val profiles = get<ProfileRepository>()
        val home = active()
        val viewModel = AppsViewModel(get(), get(), get(), get(), get(), get())
        val collector = launch(Dispatchers.Main) { viewModel.visibleApps.collect {} }
        viewModel.visibleApps.first { it.isNotEmpty() }
        viewModel.startSelecting("discord.exe")
        val before = requireNotNull(viewModel.setConnectionTypeForSelection(ConnectionType.DIRECT))
        profiles.active.first { it.channels["discord.exe"]?.type == ConnectionType.DIRECT }
        val work = requireNotNull(profiles.create(home, "Work"))

        viewModel.restoreConnectionTypes(before)

        val restored = profiles.profiles.first { all -> all.first { it.id == home }.channels["discord.exe"]?.type == ConnectionType.BYEDPI }
        assertEquals(ConnectionType.DIRECT, restored.first { it.id == work }.channels["discord.exe"]?.type)
        collector.cancel()
    }

    @Test
    fun revealingAnAppClearsTheFilterThatHidesIt() = runBlocking {
        val viewModel = AppsViewModel(get(), get(), get(), get(), get(), get())
        viewModel.selectFilter(AppFilter.Channel(ConnectionType.BLOCK))
        viewModel.appSearch.search("chrome")
        viewModel.startSelecting("chrome.exe")

        viewModel.reveal("missing.exe")
        viewModel.reveal("telegram.exe")

        assertEquals("telegram.exe", viewModel.revealing.first { it != null })
        assertEquals(null, viewModel.filter.value)
        assertEquals("", viewModel.appSearch.query)
        assertEquals(AppsMode.Browsing, viewModel.mode.value)
        viewModel.onRevealed()
        assertEquals(null, viewModel.revealing.value)
    }

    @Test
    fun rendersDocScreenshots() {
        assumeTrue(System.getProperty(DOC_SCREENSHOTS) == "true")
        runBlocking {
            get<SettingsRepository>().update { it.copy(homeHintSeen = true, appsHintSeen = true) }
            seedStrategies()
        }
        val systemLocale = Locale.getDefault()
        try {
            WRITTEN_DOC_LANGUAGES.forEach { language ->
                val locale = Locale.forLanguageTag(language)
                Locale.setDefault(locale)
                val direction = if (ComponentOrientation.getOrientation(locale).isLeftToRight) LayoutDirection.Ltr else LayoutDirection.Rtl
                val dir = File(DOC_IMAGES, language).apply { mkdirs() }
                val screens = mapOf<String, Pair<Int, @Composable () -> Unit>>(
                    "main" to (600 to { MainScreen() }),
                    "apps" to (300 to { Surface { Apps() } }),
                    "byedpi" to (420 to { Surface { ByeDpi() } })
                )
                screens.forEach { (name, screen) ->
                    val (height, content) = screen
                    render(name, width = 400, height = height, dark = true, target = File(dir, "$name.webp")) {
                        CompositionLocalProvider(LocalLayoutDirection provides direction) { content() }
                    }
                }
            }
        } finally {
            Locale.setDefault(systemLocale)
        }
    }

    private suspend fun seedStrategies() {
        val history = get<ByeDpiHistory>()
        val sites = get<ByeDpiSiteLists>().active().flatMap { group -> group.sites.map { it to group.name } }
        DOC_STRATEGIES.reversed().forEach { (args, reachable) ->
            history.remember(args)
            reachable?.let { count ->
                history.saveResults(args, TestNetwork.Wifi, sites.mapIndexed { index, (host, group) -> SiteResult(host, group, index < count) })
            }
        }
        history.apply(active(), DOC_STRATEGIES.first().first)
    }

    @Test
    fun rendersUpdatePrompt() {
        val updates = foundUpdates()
        render("main-update", width = 420, height = 860) { MainScreen(updates = updates) }
        render("update", width = 420, height = 600) {
            LaunchedEffect(updates) {
                updates.found.filterNotNull().first()
                updates.showFound()
            }
            UpdatePrompt(updates)
        }
    }

    private fun foundUpdates(): UpdateViewModel {
        val release = AppRelease(
            version = AppVersion.parse("1.4.0")!!,
            pageUrl = "https://github.com/yulbax/ERKIN/releases/tag/v1.4.0",
            assets = listOf(ReleaseAsset("ERKIN-1.4.0-windows-x86_64.msi", "https://example.com", 1, null)),
            notes = "## ERKIN 1.4.0\n\n### Improvements\n- Faster **server test**\n- Smaller download"
        )
        return UpdateViewModel(UpdateChecker(FakeVersionInfo, NoUpdatePlatform) { listOf(release) }, UpdateDownloader(), NoUpdatePlatform)
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        dark: Boolean = false,
        fontScale: Float = 1f,
        palette: Palette = Palette.DEFAULT,
        target: File = File(outputDir, "$name.png"),
        content: @Composable () -> Unit
    ) = runBlocking {
        withContext(Dispatchers.Main) {
            val owner = TestOwner()
            val scene = ImageComposeScene(width = width * 2, height = height * 2, density = Density(2f, fontScale)) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner,
                    LocalViewModelStoreOwner provides owner
                ) {
                    ERKINTheme(darkTheme = dark, palette = palette) { content() }
                }
            }
            try {
                val start = System.nanoTime()
                repeat(40) {
                    scene.render(System.nanoTime() - start)
                    delay(50)
                }
                val image = scene.render(System.nanoTime() - start)
                val encoded = if (target.extension == "webp") {
                    image.encodeToData(EncodedImageFormat.WEBP, WEBP_QUALITY)
                } else {
                    image.encodeToData(EncodedImageFormat.PNG)
                }
                val bytes = requireNotNull(encoded).bytes
                target.writeBytes(bytes)
                assertTrue(bytes.isNotEmpty())
            } finally {
                scene.close()
                owner.viewModelStore.clear()
            }
        }
    }

    private suspend fun active(): ProfileId = get<ProfileRepository>().active().id

    private inline fun <reified T : Any> get(): T = org.koin.core.context.GlobalContext.get().get()

    private class TestOwner : LifecycleOwner, ViewModelStoreOwner {
        private val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore = ViewModelStore()
    }

    private val ruleLists = TestRuleLists()

    private object TestGeoStore : GeoDataStore {
        override fun installedAt(base: GeoBase): Long? = INSTALLED_AT
        override fun stagingDir(): Path = Path(Files.createTempDirectory("geo").toString())
        override suspend fun install(base: GeoBase, source: Path): Set<String> = emptySet()
    }

    private class TestRuleLists : RuleListStore {
        val dir: File = Files.createTempDirectory("rule-lists").toFile()
        override fun installedAt(fileName: String): Long? = File(dir, fileName).takeIf(File::isFile)?.lastModified()
        override fun stagingDir(): Path = Path(dir.path)
        override suspend fun install(key: String, source: Path, format: RuleSetFormat, kind: RuleSetKind?) =
            InstalledSet(kind ?: RuleSetKind.DOMAIN, 0)
        override suspend fun remove(fileName: String) = Unit
    }

    private companion object {
        const val INSTALLED_AT = 1_765_000_000_000L
        const val DOC_SCREENSHOTS = "erkin.docScreenshots"
        const val WEBP_QUALITY = 90
        const val CONNECTION_TABLE = """{"rows":[
            {"process":"telegram.exe","host":"api.telegram.org","inbound":"Tun","route":"p1","rule":"ProcessName","up":12000,"down":540000,"active":1,"connections":2,"lastSeen":1},
            {"process":"discord.exe","host":"gateway.discord.gg","inbound":"Tun","route":"byedpi","rule":"DomainSuffix","up":4000,"down":320000,"active":1,"connections":1,"lastSeen":1},
            {"process":"chrome.exe","host":"rr3---sn-4g5e.googlevideo.com","inbound":"Tun","route":"byedpi","rule":"AND","up":90000,"down":14800000,"active":1,"connections":6,"lastSeen":1},
            {"process":"chrome.exe","host":"rr5---sn-x2.googlevideo.com","inbound":"Tun","route":"byedpi","rule":"AND","up":9000,"down":2100000,"active":1,"connections":2,"lastSeen":1},
            {"process":"chrome.exe","host":"www.google.com","inbound":"Tun","route":"p1","rule":"DomainSuffix","up":20000,"down":1200000,"active":1,"connections":3,"lastSeen":1},
            {"process":"chrome.exe","host":"esia.gosuslugi.ru","inbound":"Tun","route":"DIRECT","rule":"RuleSet","up":3000,"down":56000,"active":0,"connections":1,"lastSeen":1},
            {"process":"chrome.exe","host":"ads.doubleclick.net","inbound":"Tun","route":"REJECT","connections":2,"lastSeen":1},
            {"process":"chrome.exe","host":"track.adnetwork.com","inbound":"Tun","route":"REJECT","connections":1,"lastSeen":1},
            {"host":"1.1.1.1","inbound":"Inner","route":"p1","up":5000,"down":17000,"active":1,"connections":4,"lastSeen":1},
            {"host":"www.cloudflare.com","inbound":"Socks5","inName":"probe-in","rule":"InName","payload":"probe-in","route":"p1","up":800,"down":2400,"active":0,"connections":1,"lastSeen":1}
        ]}"""
        val DOC_IMAGES = File("src/commonMain/composeResources/files/docs/img")
        val DOC_STRATEGIES = listOf<Pair<String, Int?>>(
            "-o1 -d1 -a1 -At,r,s -s1 -d1 -s5+s -s10+s -s15+s -s20+s -r1+s -S -a1" to 32,
            "-f-200 -Qr -s3:5+sm -a1 -As -d1 -s4+sm -s8+sh -f-300 -d6+sh -a1" to 30,
            "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1" to 19,
            "-n \"vk.com\" -Qr -f-204 -s1:5+sm -a1" to null
        )
    }

    private object SilentLog : AppLog {
        override fun i(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, t: Throwable?) = Unit
        override fun e(tag: String, message: String, t: Throwable?) = Unit
    }

    private object NoStoredHwid : HwidStore {
        override fun read(): String? = null

        override fun write(hwid: String?) = Unit
    }

    private object NoSubscriptions : SubscriptionServerSource {
        override suspend fun fetch(url: String): FetchedSubscription = FetchedSubscription(emptyList())
    }

    private object NoUpdatePlatform : UpdatePlatform {
        override val assetSuffix: String = "windows-x86_64.msi"
        override val downloadDir: File = File("build/update-test")
        override fun install(file: File) = Unit
    }

    private object FakeVersionInfo : VersionInfo {
        override val appVersion: String = "1.3.0"
        override val build: String? = null
        override val byeDpiVersion: String = "17.3"
        override suspend fun coreVersion(): String = "1.13.16"
    }

    private class LinuxPrograms(listed: List<InstalledApp>, private val path: List<InstalledApp>) : InstalledAppsSource {
        override val installedApps: StateFlow<List<InstalledApp>> = MutableStateFlow(listed)
        override val isLoading: StateFlow<Boolean> = MutableStateFlow(false)
        override val error: StateFlow<String?> = MutableStateFlow(null)
        override val listsEveryProgram: Boolean = true
        override suspend fun everyProgram(): List<InstalledApp> = path
        override fun retry() = Unit
        override fun refresh() = Unit
    }

    private class FakeInstalledApps(apps: List<InstalledApp>) : InstalledAppsSource {
        override val installedApps: StateFlow<List<InstalledApp>> = MutableStateFlow(apps)
        override val isLoading: StateFlow<Boolean> = MutableStateFlow(false)
        override val error: StateFlow<String?> = MutableStateFlow(null)
        override fun retry() = Unit
        override fun refresh() = Unit
    }
}
