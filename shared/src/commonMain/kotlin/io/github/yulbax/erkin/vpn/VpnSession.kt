package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.rulelist.Transfer
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.core.ByeDpiArgs
import io.github.yulbax.erkin.vpn.core.ByeDpiProcess
import io.github.yulbax.erkin.vpn.core.ByeDpiQualityCheck
import io.github.yulbax.erkin.vpn.core.GroupHealth
import io.github.yulbax.erkin.vpn.core.VpnEngine
import io.github.yulbax.erkin.vpn.core.freeLoopbackPort
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class ReloadOutcome { Done, SelectionRemoved }

class VpnSession(
    private val engine: VpnEngine,
    private val byeDpi: ByeDpiProcess,
    private val store: VpnSessionStore,
    private val stateRepository: VpnStateRepository,
    private val health: HealthMonitor,
    private val failover: ServerFailover,
    private val quality: ByeDpiQualityCheck,
    private val log: AppLog,
    private val ownPackage: String,
    private val scope: CoroutineScope,
    private val requestWork: (Command) -> Unit,
    private val onByeDpiExit: (run: Long, code: Int) -> Unit,
    private val downloads: RuleDownloads = RuleDownloads.None,
    private val downloadRoute: DownloadRoute? = null
) {
    private enum class Phase { Idle, Starting, Running, Stopping }

    @Volatile private var phase = Phase.Idle
    @Volatile var generation = 0L
        private set

    private var appliedConfig: AppliedConfig? = null
    private var byeDpiArgs: List<String> = ByeDpiArgs.DEFAULT
    private var byeDpiPort = 0
    private var byeDpiRun = 0L
    private var byeDpiStartedAt: TimeMark? = null
    private var rapidByeDpiExits = 0
    private var routeWatchJob: Job? = null
    private var byeDpiCheckJob: Job? = null
    private var failoverJob: Job? = null
    private var downloadJob: Job? = null
    @Volatile private var pending = PendingDownloads()
    @Volatile private var round: DownloadRound? = null
    @Volatile private var serverAnswered = false
    private val missedChecks = MissedChecks()
    private val recovery = RecoveryLadder()

    val isIdle: Boolean get() = phase == Phase.Idle
    val configName: String get() = appliedConfig?.configName.orEmpty()
    private val isRunning: Boolean get() = phase == Phase.Running

    private val byeDpiProbePort: Int get() = engine.byeDpiProbePort(byeDpiPort)

    suspend fun start(systemInitiated: Boolean) {
        if (phase != Phase.Idle) return
        phase = Phase.Starting
        generation++
        rapidByeDpiExits = 0
        recovery.reset()
        serverAnswered = false
        missedChecks.reset()
        log.i(TAG, "start requested system=$systemInitiated")
        stateRepository.update(VpnState.Connecting)
        appliedConfig = null
        store.refreshServers()
        val inputs = store.load()
        missedChecks.toSwitch = inputs.missesToSwitch
        byeDpiArgs = ByeDpiArgs.parse(inputs.profile.byeDpiArgs)
        byeDpiPort = freeLoopbackPort()
        val composed = compose(inputs)
        val config = if (composed.pending.isEmpty) composed else composed.closed()
        log.i(
            TAG,
            "config: server='${config.configName}' servers=${config.engineConfig.proxies.size} " +
                "vpnApps=${config.engineConfig.vpnPackages.size} " +
                "byedpiApps=${config.engineConfig.byeDpiPackages.size} " +
                "byedpiPort=$byeDpiPort"
        )
        if (config.needsByeDpi) startByeDpi()
        engine.start(config.engineConfig)
        commit(config)
        phase = Phase.Running
        log.i(TAG, "engine started")
        watchRouting()
        followDownloads(composed)
        if (config.isClosed) {
            log.i(TAG, "rules are still downloading; only ERKIN's own traffic passes")
            stateRepository.update(VpnState.LoadingRules())
        } else {
            stateRepository.update(VpnState.Verifying)
            startHealth()
        }
        scope.launch { store.refreshDueSubscriptions() }
    }

    suspend fun reload(): ReloadOutcome {
        if (!isRunning) return ReloadOutcome.Done
        val inputs = store.load()
        missedChecks.toSwitch = inputs.missesToSwitch
        val current = checkNotNull(appliedConfig) { "VPN has no applied config" }
        val composed = runCatching { compose(inputs) }.getOrElse { error ->
            if (inputs.main == MainServer.None) {
                log.i(TAG, "selected server removed and nothing else to run; stopping")
                return ReloadOutcome.SelectionRemoved
            }
            throw error
        }
        val staysClosed = current.isClosed && !composed.pending.isEmpty
        val desired = if (staysClosed) composed.closed() else composed
        followDownloads(composed)
        if (staysClosed) {
            stateRepository.update(VpnState.LoadingRules(round?.failed(composed.pending).orEmpty()))
        }
        if (!desired.runsDifferentlyFrom(current)) {
            if (desired.configName != current.configName) commit(desired)
            return ReloadOutcome.Done
        }

        if (desired.selectedTag != current.selectedTag) {
            recovery.reset()
            serverAnswered = false
            missedChecks.reset()
        }
        if (staysClosed) {
            applyReload(desired)
            return ReloadOutcome.Done
        }
        if (current.isClosed) log.i(TAG, "rules are ready; opening the tunnel to every app")
        resetChannels()
        applyReload(desired)
        startHealth()
        return ReloadOutcome.Done
    }

    fun reapplyApps() {
        if (!isRunning) return
        val config = appliedConfig ?: return
        try {
            engine.reloadRouting(config.engineConfig)
        } catch (t: Throwable) {
            log.w(TAG, "could not re-apply the apps", t)
        }
    }

    fun rejectLogin() {
        if (!isRunning) return
        log.w(TAG, "the server rejected the login; stopping")
        fail(VpnFailure.LoginRejected)
    }

    suspend fun recover() {
        if (!isRunning || failoverJob?.isActive == true) return
        when (recovery.next()) {
            RecoveryStep.RECONNECT -> {
                log.i(TAG, "vpn channel down; reloading service")
                resetChannels()
                applyReload(compose(store.load()))
                startHealth()
            }
            RecoveryStep.REFRESH_SUBSCRIPTION -> {
                log.i(TAG, "vpn channel still down after ${RecoveryLadder.RECONNECTS_BEFORE_SWITCH} reloads; refreshing the subscription")
                refreshSubscription()
            }
        }
    }

    fun serverFailing() {
        if (!isRunning || failoverJob?.isActive == true || appliedConfig?.engineConfig?.balancer != null) return
        log.i(TAG, "the server missed ${missedChecks.toSwitch} checks in a row; looking for another server of its group")
        failoverJob = scope.launch {
            try {
                if (failover.replace(testAgain = serverAnswered)) requestWork(Command.Reload)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                log.w(TAG, "server switch failed", t)
            }
        }
    }

    private fun refreshSubscription() {
        failoverJob = scope.launch {
            try {
                failover.refreshSubscription()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                log.w(TAG, "server switch failed", t)
            }
            requestWork(Command.Reload)
        }
    }

    fun checkByeDpi() {
        if (!isRunning || !byeDpi.isRunning) return
        if (byeDpiCheckJob?.isActive == true) return
        val network = appliedConfig?.engineConfig?.network ?: return
        val port = byeDpiProbePort
        val checkGeneration = generation
        byeDpiCheckJob = scope.launch {
            stateRepository.updateStats { it.copy(byedpiChecking = true) }
            try {
                val result = quality.check(port, network)
                ensureActive()
                if (isRunning && generation == checkGeneration && byeDpi.isRunning) {
                    stateRepository.updateStats {
                        it.copy(
                            byedpiChecking = false,
                            byedpiReachable = result.reachable,
                            byedpiTotal = result.total
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                log.w(TAG, "ByeDPI quality check failed", t)
                if (isRunning && generation == checkGeneration) {
                    stateRepository.updateStats { it.copy(byedpiChecking = false) }
                }
            }
        }
    }

    suspend fun restartByeDpi() {
        if (!isRunning) return
        val args = ByeDpiArgs.parse(store.load().profile.byeDpiArgs)
        if (args == byeDpiArgs) return
        byeDpiArgs = args
        if (!byeDpi.isRunning) return
        log.i(TAG, "byedpi arguments changed; restarting it")
        byeDpiCheckJob?.cancel()
        stopByeDpi()
        startByeDpi()
        startHealth()
    }

    fun onByeDpiExited(run: Long, code: Int) {
        if (run != byeDpiRun || !byeDpi.isRunning) return
        log.w(TAG, "byedpi exited unexpectedly code=$code")
        runCatching { byeDpi.stop() }
        stateRepository.byeDpiStopped()

        val config = appliedConfig ?: return
        if (!isRunning || !config.needsByeDpi) return
        val stable = (byeDpiStartedAt?.elapsedNow() ?: Duration.ZERO) >= BYEDPI_STABLE_RUNTIME
        rapidByeDpiExits = if (stable) 1 else rapidByeDpiExits + 1
        if (rapidByeDpiExits > MAX_RAPID_BYEDPI_EXITS) fail(VpnFailure.ByeDpiCrashed(code))
        startByeDpi()
        startHealth()
    }

    fun onThroughput(uplinkBytesPerSec: Long, downlinkBytesPerSec: Long) {
        if (!isRunning) return
        stateRepository.updateStats { it.copy(uplink = uplinkBytesPerSec, downlink = downlinkBytesPerSec) }
    }

    fun onGroupHealth(health: GroupHealth?) {
        if (!isRunning) return
        stateRepository.updateStats { it.copy(groupHealth = health) }
    }

    fun markStopping() {
        if (phase != Phase.Idle) phase = Phase.Stopping
    }

    fun stop(finalState: VpnState) {
        try {
            log.i(TAG, "stop state=${finalState::class.simpleName}")
            phase = Phase.Stopping
            generation++
            runCatching { routeWatchJob?.cancel() }
            routeWatchJob = null
            runCatching { health.close() }
            runCatching { byeDpiCheckJob?.cancel() }
            byeDpiCheckJob = null
            runCatching { failoverJob?.cancel() }
            failoverJob = null
            runCatching { downloadJob?.cancel() }
            downloadJob = null
            pending = PendingDownloads()
            round = null
            runCatching { engine.stop() }
                .onFailure { log.w(TAG, "failed to stop engine", it) }
            runCatching { stopByeDpi() }
                .onFailure { log.w(TAG, "failed to stop ByeDPI", it) }
            appliedConfig = null
            downloadRoute?.tunnel = null
            runCatching { stateRepository.resetStats() }
            runCatching { stateRepository.update(finalState) }
        } finally {
            phase = Phase.Idle
        }
    }

    private fun commit(config: AppliedConfig) {
        appliedConfig = config
        downloadRoute?.tunnel = config.selectedTag.takeIf { it.isNotEmpty() }?.let {
            SocksEndpoint(engine.probeSocksPort, SocksCredentials(engine.probeUsername, engine.probePassword))
        }
        stateRepository.updateStats {
            it.copy(
                configName = config.configName,
                byeDpiPort = if (config.needsByeDpi) byeDpiProbePort else 0
            )
        }
    }

    private suspend fun compose(inputs: SessionInputs): AppliedConfig =
        EngineConfigComposer.compose(inputs, ownPackage, byeDpiPort, downloads.inventory(), downloads::installed)

    private fun followDownloads(composed: AppliedConfig) {
        val next = composed.pending
        val route = composed.selectedTag
        pending = next
        if (next.isEmpty) {
            downloadJob?.cancel()
            downloadJob = null
            round = null
            stateRepository.updateStats { it.copy(loadingRules = false) }
            return
        }
        val current = round
        if (current != null && !current.needsRestartFor(next, route)) return
        if (current != null) {
            val added = next.files - current.downloads.files.toSet()
            log.i(DOWNLOADS_TAG, "restarting the round: ${if (added.isNotEmpty()) "new files $added" else "server changed"}")
        }
        downloadJob?.cancel()
        round = DownloadRound(next, route)
        val sessionGeneration = generation
        downloadJob = scope.launch {
            var attempt = 0
            while (generation == sessionGeneration) {
                val wanted = pending
                round = DownloadRound(wanted, route)
                stateRepository.updateStats { it.copy(loadingRules = true, rulesProgress = null) }
                log.i(DOWNLOADS_TAG, "${if (attempt == 0) "round" else "retry $attempt"} via ${route.ifEmpty { "direct" }}: ${wanted.files}")
                try {
                    downloads.fetch(wanted) { transfer -> stateRepository.updateStats { it.copy(rulesProgress = progressStep(transfer)) } }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    log.w(TAG, "rule download failed", t)
                }
                round = DownloadRound(wanted, route, finished = true)
                stateRepository.updateStats { it.copy(loadingRules = false) }
                requestWork(Command.Reload)
                delay(DOWNLOAD_RETRY_DELAYS[attempt.coerceAtMost(DOWNLOAD_RETRY_DELAYS.lastIndex)])
                attempt++
            }
        }
    }

    private fun startByeDpi() {
        if (byeDpi.isRunning) return
        val run = ++byeDpiRun
        byeDpiStartedAt = TimeSource.Monotonic.markNow()
        byeDpi.start(byeDpiPort, byeDpiArgs) { code -> onByeDpiExit(run, code) }
        stateRepository.updateStats { it.copy(byeDpiPort = byeDpiProbePort) }
    }

    private fun stopByeDpi() {
        stateRepository.byeDpiStopped()
        byeDpi.stop()
    }

    private fun resetChannels() {
        health.stop()
        byeDpiCheckJob?.cancel()
        stateRepository.channelsReconnecting()
        stateRepository.update(VpnState.Verifying)
    }

    private fun applyReload(config: AppliedConfig) {
        val startedForReload = config.needsByeDpi && !byeDpi.isRunning
        if (startedForReload) startByeDpi()
        try {
            engine.reloadRouting(config.engineConfig)
        } catch (t: Throwable) {
            if (startedForReload) {
                runCatching { stopByeDpi() }.onFailure { t.addSuppressed(it) }
            }
            throw t
        }
        if (!config.needsByeDpi && byeDpi.isRunning) stopByeDpi()
        commit(config)
    }

    @OptIn(FlowPreview::class)
    private fun watchRouting() {
        routeWatchJob?.cancel()
        routeWatchJob = scope.launch {
            launch {
                store.inputs()
                    .debounce(300.milliseconds)
                    .collect { requestWork(Command.Reload) }
            }
            launch {
                store.inputs()
                    .map { it.profile.byeDpiArgs }
                    .distinctUntilChanged()
                    .collect { requestWork(Command.RestartByeDpi) }
            }
        }
    }

    private fun startHealth() {
        val config = appliedConfig?.takeUnless { it.isClosed } ?: return
        health.start(
            scope = scope,
            params = HealthParams(
                engine = engine,
                byeDpiPort = byeDpiProbePort.takeIf { byeDpi.isRunning },
                vpnActive = config.vpnActive,
                activeTag = config.engineConfig.activeProxyTag,
                activeServer = ProxyTag.serverId(config.engineConfig.activeProxyTag),
                boundServers = config.engineConfig.serverTags.keys,
                onVpnMissed = { if (missedChecks.missed()) requestWork(Command.ServerFailing) },
                onVpnDown = { requestWork(Command.Recover) },
                onLoginRejected = { requestWork(Command.RejectLogin) },
                onVpnUp = {
                    recovery.reset()
                    serverAnswered = true
                    missedChecks.reset()
                },
                onByedpiChanged = { requestWork(Command.CheckByeDpi) }
            )
        )
    }

    private companion object {
        const val TAG = "VpnSession"
        const val DOWNLOADS_TAG = "RuleDownloads"
        val BYEDPI_STABLE_RUNTIME = 30_000.milliseconds
        const val MAX_RAPID_BYEDPI_EXITS = 3
        val DOWNLOAD_RETRY_DELAYS = listOf(5.seconds, 15.seconds, 30.seconds, 60.seconds)
        const val PROGRESS_STEPS = 200

        fun progressStep(transfer: Transfer): Float? =
            transfer.total?.let { (transfer.fraction * PROGRESS_STEPS).toInt() / PROGRESS_STEPS.toFloat() }
    }
}
