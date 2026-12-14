package io.github.yulbax.erkin.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import io.github.yulbax.erkin.data.RoutedApps
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.util.ErkinLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Duration.Companion.milliseconds

class BootReceiver : BroadcastReceiver(), KoinComponent {
    private val settings: SettingsRepository by inject()
    private val profiles: ProfileRepository by inject()
    private val log: ErkinLog by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeout(RECEIVER_TIMEOUT) {
                    val autoConnect = settings.settings.first().autoConnect
                    val profile = profiles.active()
                    val serverSelected = profile.main != MainRoute.None
                    val runsWithoutServer = RoutedApps.from(
                        profile.channels.filterKeys { context.packageManager.isInstalled(it) }
                    ).runsWithoutServer
                    val consentGranted = VpnService.prepare(context) == null
                    if (autoConnect && (serverSelected || runsWithoutServer) && consentGranted) {
                        log.i(TAG, "boot received: starting VPN")
                        ErkinVpnService.start(context)
                    } else {
                        log.i(
                            TAG,
                            "autostart skipped: autoConnect=$autoConnect " +
                                "serverSelected=$serverSelected runsWithoutServer=$runsWithoutServer consent=$consentGranted"
                        )
                    }
                }
            } catch (error: CancellationException) {
                log.w(TAG, "autostart timed out", error)
            } catch (error: Exception) {
                log.e(TAG, "autostart failed", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "Autostart"
        val RECEIVER_TIMEOUT = 8_000.milliseconds
    }
}
