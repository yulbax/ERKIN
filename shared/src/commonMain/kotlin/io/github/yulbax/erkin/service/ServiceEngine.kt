package io.github.yulbax.erkin.service

import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.ProbeUrls
import io.github.yulbax.erkin.vpn.core.EngineConfig
import io.github.yulbax.erkin.vpn.core.EngineListener
import io.github.yulbax.erkin.vpn.core.VpnEngine
import io.github.yulbax.erkin.vpn.core.freeLoopbackPort
import io.github.yulbax.erkin.vpn.core.randomToken
import io.github.yulbax.erkin.vpn.mihomo.DesktopOs
import io.github.yulbax.erkin.vpn.mihomo.MihomoConfigBuilder
import io.github.yulbax.erkin.vpn.mihomo.MihomoPlatform
import io.github.yulbax.erkin.vpn.mihomo.ProbeInbound
import io.github.yulbax.erkin.vpn.mihomo.SystemDns
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

class ServiceEngine(
    private val service: ServiceConnector,
    private val directProcesses: List<String>,
    private val desktopOs: DesktopOs,
    private val systemDns: () -> SystemDns,
    private val listener: EngineListener,
    private val log: AppLog
) : VpnEngine {

    override val probeSocksPort: Int = freeLoopbackPort()
    override val probeUsername: String = randomToken()
    override val probePassword: String = randomToken()
    private val byeDpiProbeSocksPort: Int = freeLoopbackPort()

    private val lock = SynchronizedObject()
    @Volatile private var client: ServiceClient? = null
    @Volatile private var balancer: String? = null
    private var traffic: Job? = null

    override fun start(config: EngineConfig) = synchronized(lock) {
        check(client == null) { "mihomo is already running" }
        launch(config)
    }

    override fun reloadRouting(config: EngineConfig) = synchronized(lock) {
        val running = client?.takeIf { it.isOpen }
        if (running == null) {
            terminate()
            launch(config)
            return@synchronized
        }
        try {
            running.reload(buildConfig(config), MihomoConfigBuilder.BYEDPI_PROXY, config.network.byeDpiDns.resolvers(), directProcesses, config.ruledApps)
            balancer = config.balancer?.tag
        } catch (refused: IllegalStateException) {
            log.i(TAG, "the service could not keep the tunnel (${refused.message}); restarting mihomo")
            terminate()
            launch(config)
        }
    }

    override fun byeDpiProbePort(byeDpiPort: Int): Int = byeDpiProbeSocksPort

    override fun stop() = synchronized(lock) {
        terminate()
    }

    private fun launch(config: EngineConfig) {
        balancer = config.balancer?.tag
        val connected = service.control()
        connected.start(buildConfig(config), MihomoConfigBuilder.BYEDPI_PROXY, config.network.byeDpiDns.resolvers(), directProcesses, config.ruledApps)
        client = connected
        log.i(TAG, "mihomo started by the ERKIN service ${service.peek()?.version.orEmpty()}")
        traffic = sampleTraffic()
    }

    private fun sampleTraffic(): Job = CoroutineScope(Dispatchers.IO).launch {
        var last: ServiceClient.Traffic? = null
        while (isActive) {
            val now = runCatching { service.running()?.traffic() }.getOrNull()
            if (now != null) {
                last?.let { listener.onThroughput(now.up - it.up, now.down - it.down) }
                last = now
                listener.onGroupHealth(balancer?.let { tag -> runCatching { service.running()?.groupHealth(tag, ProbeUrls.VPN) }.getOrNull() })
            }
            delay(SAMPLE_PERIOD)
        }
    }

    private fun terminate() {
        val stopping = client ?: return
        client = null
        traffic?.cancel()
        traffic = null
        if (stopping.isOpen) runCatching { stopping.stop() }.onFailure { log.w(TAG, "mihomo stop failed", it) }
    }

    private fun buildConfig(config: EngineConfig): String = MihomoConfigBuilder.build(
        engine = config,
        probe = ProbeInbound(probeSocksPort, probeUsername, probePassword),
        platform = MihomoPlatform.Desktop(desktopOs, directProcesses, systemDns(), byeDpiProbeSocksPort)
    )

    private companion object {
        const val TAG = "ServiceEngine"
        val SAMPLE_PERIOD = 1.seconds
    }
}
