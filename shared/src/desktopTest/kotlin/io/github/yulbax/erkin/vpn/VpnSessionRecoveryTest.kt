package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.vpn.core.RulePart
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.rulelist.InstalledRuleList
import io.github.yulbax.erkin.rulelist.Transfer
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.ByeDpiProcess
import io.github.yulbax.erkin.vpn.core.ByeDpiReachability
import io.github.yulbax.erkin.vpn.core.EngineConfig
import io.github.yulbax.erkin.vpn.core.VpnEngine
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnSessionRecoveryTest {

    @Test
    fun refreshingTheSubscriptionDoesNotHoldTheCommandLoopAndKeepsTheServer() = runBlocking {
        val refreshing = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val store = Store(refreshing, release)
        val engine = Engine()
        val requested = CopyOnWriteArrayList<Command>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = sessionOf(store, engine, scope, requested)
        try {
            session.start(systemInitiated = false)
            repeat(RecoveryLadder.RECONNECTS_BEFORE_SWITCH) { session.recover() }
            assertEquals(RecoveryLadder.RECONNECTS_BEFORE_SWITCH, engine.reloads.get())

            withTimeout(1_000) { session.recover() }
            withTimeout(1_000) { refreshing.await() }
            session.recover()
            assertEquals(RecoveryLadder.RECONNECTS_BEFORE_SWITCH, engine.reloads.get())
            assertTrue(requested.isEmpty())

            release.complete(Unit)
            withTimeout(2_000) { while (requested.isEmpty()) delay(10) }
            assertEquals(listOf<Command>(Command.Reload), requested.toList())
            assertEquals(emptyList<Long>(), store.selected.map { it.id })
        } finally {
            session.stop(VpnState.Disconnected)
            scope.cancel()
        }
    }

    @Test
    fun reapplyingTheAppsReloadsTheRoutingOnlyWhileRunning() = runBlocking {
        val store = Store(CompletableDeferred(), CompletableDeferred())
        val engine = Engine()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = sessionOf(store, engine, scope, CopyOnWriteArrayList())
        try {
            session.reapplyApps()
            assertTrue(engine.reloaded.isEmpty())

            session.start(systemInitiated = false)
            session.reapplyApps()
            assertEquals(1, engine.reloaded.size)
            assertEquals(listOf("org.vpn"), engine.reloaded.single().tunneledPackages)

            session.stop(VpnState.Disconnected)
            session.reapplyApps()
            assertEquals(1, engine.reloaded.size)
        } finally {
            session.stop(VpnState.Disconnected)
            scope.cancel()
        }
    }

    @Test
    fun profilesThatDifferOnlyInTheirNetworkAreAppliedOnReload() = runBlocking {
        val store = SwitchingStore(sessionInputs(listOf(App("org.vpn", "Vpn", false, ConnectionType.VPN)), SERVERS))
        val engine = Engine()
        val requested = CopyOnWriteArrayList<Command>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = sessionOf(store, engine, scope, requested)
        try {
            session.start(systemInitiated = false)
            withTimeout(2_000) { while (Command.Reload !in requested) delay(10) }
            session.reload()
            assertEquals(0, engine.reloads.get())
            requested.clear()

            store.current.update { it.copy(profile = it.profile.copy(id = ProfileId(2), network = it.profile.network.copy(mtu = 1300))) }

            withTimeout(2_000) { while (Command.Reload !in requested) delay(10) }
            session.reload()
            assertEquals(listOf(1300), engine.reloaded.map { it.network.mtu })
        } finally {
            session.stop(VpnState.Disconnected)
            scope.cancel()
        }
    }

    @Test
    fun rulesStillDownloadingKeepTheTunnelClosedAndOnlyANewFileStartsARoundAtOnce() = runBlocking {
        val country = ruleOf(RuleMatch.COUNTRY, "RU", RuleTarget.DIRECT)
        val list = ruleOf(RuleMatch.RULE_SET, "https://example.com/ads.txt", RuleTarget.BLOCK)
        val inputs = sessionInputs(listOf(App("org.vpn", "Vpn", false, ConnectionType.VPN)), SERVERS)
        val store = SwitchingStore(inputs.withRules(listOf(country)))
        val engine = Engine()
        val states = VpnStateRepository()
        val downloads = Downloads()
        val requested = CopyOnWriteArrayList<Command>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = sessionOf(store, engine, scope, requested, states, downloads)
        try {
            session.start(systemInitiated = false)
            assertTrue(engine.started.single().loading)
            assertEquals(emptyList<RoutingRule>(), engine.started.single().rules)
            assertEquals(VpnState.LoadingRules(), states.state.value)

            withTimeout(2_000) { while (downloads.done.get() < 1 || states.stats.value.loadingRules) delay(10) }
            session.reload()
            assertEquals(VpnState.LoadingRules(listOf(PendingRule.Country("RU"))), states.state.value)
            assertEquals(setOf(GeoBase.SITE, GeoBase.IP), downloads.asked.single().bases)

            session.reload()
            delay(200)
            assertEquals(1, downloads.asked.size)

            downloads.arrive = true
            store.current.value = inputs.withRules(listOf(country, list))
            session.reload()
            withTimeout(2_000) { while (downloads.done.get() < 2) delay(10) }
            assertEquals(setOf(list.conditions.single().value), downloads.asked.last().lists)
            session.reload()

            val opened = engine.reloaded.single()
            assertFalse(opened.loading)
            assertEquals(listOf(country, list), opened.rules.map { it.rule })
            assertEquals(listOf(RulePart.Geo(GeoRuleType.GEOSITE, "category-ru"), RulePart.Geo(GeoRuleType.GEOIP, "ru")), opened.rules.first().parts)
            assertEquals(VpnState.Verifying, states.state.value)
            assertFalse(states.stats.value.loadingRules)
        } finally {
            session.stop(VpnState.Disconnected)
            scope.cancel()
        }
    }

    private class Downloads : RuleDownloads {
        @Volatile var arrive = false
        @Volatile private var codes = emptyMap<GeoBase, Set<String>>()
        @Volatile private var lists = emptySet<String>()
        val asked = CopyOnWriteArrayList<PendingDownloads>()
        val done = AtomicInteger()

        override fun installed(url: String): InstalledRuleList? = InstalledRuleList(setOf(RuleSetKind.DOMAIN), 1).takeIf { url in lists }

        override suspend fun inventory(): GeoInventory = GeoInventory(codes)

        override suspend fun fetch(pending: PendingDownloads, onTransfer: (Transfer) -> Unit) {
            asked += pending
            if (arrive) {
                codes = mapOf(GeoBase.IP to setOf("ru"), GeoBase.SITE to setOf("category-ru"))
                lists = pending.lists
            }
            done.incrementAndGet()
        }
    }

    private class SwitchingStore(inputs: SessionInputs) : FixedStore(inputs) {
        val current = MutableStateFlow(inputs)
        override fun inputs(): Flow<SessionInputs> = current
    }

    private fun sessionOf(
        store: FixedStore,
        engine: Engine,
        scope: CoroutineScope,
        requested: CopyOnWriteArrayList<Command>,
        states: VpnStateRepository = VpnStateRepository(),
        downloads: RuleDownloads = RuleDownloads.None
    ) = VpnSession(
        engine = engine,
        byeDpi = NoByeDpi,
        store = store,
        stateRepository = states,
        health = HealthMonitor(
            VpnStateRepository(),
            SilentLog,
            ServerChecks(ServerLatencyProbe(store) { _, _, _, _, _, _ -> awaitCancellation() }, ProbeResults(), SilentLog),
            SilentChannels
        ),
        failover = ServerFailover(
            store,
            ServerChecks(ServerLatencyProbe(store) { proxies, _, _, _, _, _ -> """{"${proxies.first().tag}":40}""" }, ProbeResults(), SilentLog),
            SilentLog
        ),
        quality = { _, _ -> ByeDpiReachability(0, 0) },
        log = SilentLog,
        ownPackage = "io.github.yulbax.erkin",
        scope = scope,
        requestWork = { requested += it },
        onByeDpiExit = { _, _ -> },
        downloads = downloads
    )

    private class Store(private val refreshing: CompletableDeferred<Unit>, private val release: CompletableDeferred<Unit>) :
        FixedStore(null) {
        val selected = CopyOnWriteArrayList<ServerEntity>()

        override fun inputs(): Flow<SessionInputs> = emptyFlow()

        override suspend fun load() =
            sessionInputs(listOf(App("org.vpn", "Vpn", false, ConnectionType.VPN)), SERVERS, groups = listOf(SUBSCRIPTION))

        override suspend fun refreshSubscription(groupId: Long): ServerOperationResult {
            refreshing.complete(Unit)
            release.await()
            return ServerOperationResult.EmptySubscription
        }

        override suspend fun select(profile: ProfileId, server: ServerEntity) {
            selected += server
        }
    }

    private class Engine : VpnEngine {
        val reloads = AtomicInteger()
        val reloaded = CopyOnWriteArrayList<EngineConfig>()
        val started = CopyOnWriteArrayList<EngineConfig>()
        override val probeSocksPort: Int = 0
        override val probeUsername: String = ""
        override val probePassword: String = ""
        override fun start(config: EngineConfig) {
            started += config
        }
        override fun reloadRouting(config: EngineConfig) {
            reloads.incrementAndGet()
            reloaded += config
        }
        override fun stop() = Unit
    }

    private object NoByeDpi : ByeDpiProcess {
        override val isRunning: Boolean = false
        override fun start(port: Int, args: List<String>, onUnexpectedExit: (code: Int) -> Unit) = Unit
        override fun stop() = Unit
    }

    private object SilentChannels : ChannelProbe {
        override suspend fun byeDpiReachable(port: Int): Boolean = false
        override suspend fun country(engine: VpnEngine): ExitCountry.Known? = null
    }

    private object SilentLog : AppLog {
        override fun i(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, t: Throwable?) = Unit
        override fun e(tag: String, message: String, t: Throwable?) = Unit
    }

    private companion object {
        val SUBSCRIPTION = ServerGroupEntity(id = 7, url = "https://example.com/sub")
        val SERVERS = listOf(1L to "vless://id@example.com:443?security=tls#Amsterdam", 2L to "vless://id@example.org:443?security=tls#Berlin").map { (id, link) ->
            val parsed = requireNotNull(LinkParser.parse(link))
            ServerEntity(id = id, name = parsed.name, type = parsed.protocol.wire, link = link, outboundJson = parsed.proxyJson(), groupId = SUBSCRIPTION.id)
        }
    }
}
