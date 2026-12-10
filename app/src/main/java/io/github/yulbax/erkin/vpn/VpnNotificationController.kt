package io.github.yulbax.erkin.vpn

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.yulbax.erkin.MainActivity
import io.github.yulbax.erkin.R
import io.github.yulbax.erkin.util.createNotificationChannel
import io.github.yulbax.erkin.ui.components.formatRate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds


class VpnNotificationController(
    private val service: Service,
    private val stats: StateFlow<ConnectionStats>,
    private val alwaysOn: () -> Boolean
) {
    private val lock = Any()
    private var connected = false

    fun startForeground() {
        service.createNotificationChannel(
            CHANNEL_ID,
            service.getString(R.string.vpn_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        synchronized(lock) {
            connected = true
            ServiceCompat.startForeground(service, NOTIFICATION_ID, build(), type)
        }
    }

    fun showDisconnected(state: VpnState) = synchronized(lock) {
        connected = false
        notify(buildDisconnected(state))
        ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_DETACH)
    }

    fun dismiss() = synchronized(lock) {
        connected = false
        ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
        service.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    @OptIn(FlowPreview::class)
    fun observe(scope: CoroutineScope): Job = scope.launch {
        stats
            .map { Triple(statusLine(it), speedLine(it), it.configName) }
            .distinctUntilChanged()
            .debounce(1000.milliseconds)
            .collect {
                synchronized(lock) {
                    if (connected) runCatching { notify(build()) }
                }
            }
    }

    private fun notify(notification: Notification) =
        service.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)

    private fun buildDisconnected(state: VpnState): Notification {
        val needsConsent = state is VpnState.Error && state.failure == VpnFailure.MissingVpnPermission
        val connectIntent = if (needsConsent) openAppIntent() else PendingIntent.getForegroundService(
            service, 2,
            Intent(service, ErkinVpnService::class.java).setAction(ErkinVpnService.ACTION_START),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val status = service.getString(
            if (state is VpnState.Error) R.string.notification_connection_failed else R.string.notification_disconnected
        )
        return NotificationCompat.Builder(service, CHANNEL_ID)
            .setContentTitle(status)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(0, service.getString(R.string.vpn_notification_connect), connectIntent)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        service, 0,
        Intent(service, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun stopIntent(action: String, requestCode: Int): PendingIntent =
        if (alwaysOn()) {
            PendingIntent.getActivity(
                service, 3,
                AlwaysOnVpn.settingsIntent(),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            PendingIntent.getService(
                service, requestCode,
                Intent(service, ErkinVpnService::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

    private fun build(): Notification {
        val current = stats.value
        val title = current.configName.ifBlank { service.getString(R.string.tile_connecting) }
        val status = statusLine(current)
        return NotificationCompat.Builder(service, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(status)
            .setSubText(speedLine(current))
            .setStyle(NotificationCompat.BigTextStyle().bigText(status))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(0, service.getString(R.string.vpn_notification_pause), stopIntent(ErkinVpnService.ACTION_STOP, 1))
            .addAction(0, service.getString(R.string.vpn_notification_stop), stopIntent(ErkinVpnService.ACTION_QUIT, 4))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun statusLine(stats: ConnectionStats): String {
        val vpn = service.getString(
            if (stats.vpnUp) R.string.notification_vpn_up else R.string.notification_vpn_down
        )
        val byedpi = service.getString(
            when {
                !stats.byedpiActive -> R.string.notification_byedpi_off
                stats.byedpiUp -> R.string.notification_byedpi_up
                else -> R.string.notification_byedpi_down
            }
        )
        return "$vpn | $byedpi"
    }

    private fun speedLine(stats: ConnectionStats): String =
        if (stats.vpnUp || stats.byedpiUp) {
            service.getString(R.string.notification_speed, formatRate(stats.downlink), formatRate(stats.uplink)).trim()
        } else {
            ""
        }

    companion object {
        private const val CHANNEL_ID = "erkin_vpn"
        private const val NOTIFICATION_ID = 1
    }
}
