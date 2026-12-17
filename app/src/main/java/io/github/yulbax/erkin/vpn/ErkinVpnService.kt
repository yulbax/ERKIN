package io.github.yulbax.erkin.vpn

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import io.github.yulbax.erkin.BuildConfig
import io.github.yulbax.erkin.util.ErkinLog
import io.github.yulbax.erkin.util.LogSource
import io.github.yulbax.erkin.vpn.core.TunConfig
import io.github.yulbax.erkin.vpn.core.TunPlatform
import io.github.yulbax.erkin.vpn.mihomo.MihomoEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.net.InetSocketAddress

@SuppressLint("VpnServicePolicy")
class ErkinVpnService :
    VpnService(),
    TunPlatform,
    VpnHost,
    KoinComponent {

    private val vpnStateRepository: VpnStateRepository by inject()
    private val commandBus: VpnCommandBus by inject()
    private val networkMonitor: DefaultNetworkMonitor by inject()
    private val erkinLog: ErkinLog by inject()
    private val sessions: VpnSessionFactory by inject()
    private val alwaysOnVpn: AlwaysOnVpn by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var controller: VpnController
    private lateinit var tunSession: TunSession
    private lateinit var notification: VpnNotificationController
    private var notificationJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        tunSession = TunSession(this, networkMonitor, erkinLog)
        alwaysOnVpn.attach(::isAlwaysOn)
        notification = VpnNotificationController(this, vpnStateRepository.stats, alwaysOn = ::isAlwaysOn)
        controller = VpnController(scope, commandBus, vpnStateRepository, host = this, log = erkinLog) { controller ->
            sessions.create(
                controller = controller,
                scope = scope,
                engine = MihomoEngine(applicationContext, this, controller, erkinLog),
                byeDpi = ByeDpiRunner(
                    packageName,
                    File(applicationInfo.nativeLibraryDir, ByeDpiRunner.BINARY_NAME),
                    erkinLog.of(LogSource.BYEDPI)
                ) { fd -> protect(fd) },
                byeDpiHealthProbeUrl = BuildConfig.BYEDPI_HEALTH_PROBE_URL,
                ownPackage = packageName
            )
        }
        networkMonitor.onUnderlyingNetworkChanged = { network ->
            runCatching { setUnderlyingNetworks(network?.let { arrayOf(it) }) }
        }
        controller.launch()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> controller.stop(startId, force = false)
            ACTION_QUIT -> controller.stop(startId, force = false, end = SessionEnd.QUIT)
            else -> {
                notification.startForeground()
                controller.start(startId, systemInitiated = intent?.action != ACTION_START)
            }
        }
        return START_NOT_STICKY
    }

    override fun onSessionStarting() {
        notification.startForeground()
    }

    override fun onSessionStarted() {
        notificationJob = notification.observe(scope)
    }

    override fun allowsUserStop(): Boolean = !isAlwaysOn

    override fun onSessionStopped(stopToken: Int?, stopHost: Boolean, end: SessionEnd) {
        runCatching { notificationJob?.cancel() }
        notificationJob = null
        runCatching { tunSession.close() }
            .onFailure { erkinLog.w(TAG, "failed to close TUN", it) }
        runCatching {
            when (end) {
                SessionEnd.QUIT -> notification.dismiss()
                SessionEnd.PAUSE -> notification.showDisconnected(vpnStateRepository.state.value)
            }
        }.onFailure { erkinLog.w(TAG, "failed to update the notification after a stop", it) }
        if (stopHost) {
            runCatching {
                if (stopToken != null) stopSelfResult(stopToken) else stopSelf()
            }.onFailure { erkinLog.w(TAG, "failed to stop VPN service", it) }
        }
    }

    override fun openTun(config: TunConfig): Int = tunSession.open(config)

    override fun protectFd(fd: Int): Boolean = protect(fd)

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): Int = tunSession.findConnectionOwner(
        ipProtocol,
        InetSocketAddress(sourceAddress, sourcePort),
        InetSocketAddress(destinationAddress, destinationPort)
    )

    override fun packageNameForUid(uid: Int): String = tunSession.packageNameForUid(uid)

    override fun uidForPackageName(packageName: String): Int = tunSession.uidForPackageName(packageName)

    override fun onRevoke() {
        controller.stop(token = null, force = true)
    }

    override fun onDestroy() {
        networkMonitor.onUnderlyingNetworkChanged = null
        alwaysOnVpn.detach()
        controller.shutdownInBackground()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "io.github.yulbax.erkin.action.START"
        const val ACTION_STOP = "io.github.yulbax.erkin.action.STOP"
        const val ACTION_QUIT = "io.github.yulbax.erkin.action.QUIT"

        private const val TAG = "ErkinVpnService"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, startIntent(context))
        }

        fun startIntent(context: Context): Intent = Intent(context, ErkinVpnService::class.java).setAction(ACTION_START)

        fun quitIntent(context: Context): Intent = Intent(context, ErkinVpnService::class.java).setAction(ACTION_QUIT)
    }
}
