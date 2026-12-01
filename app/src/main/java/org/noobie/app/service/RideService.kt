package org.noobie.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.noobie.app.MainActivity
import org.noobie.app.alerts.RideAlerts
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.alerts.Voice
import org.noobie.app.ble.WheelLink
import org.noobie.app.ble.WheelLink.LinkState
import java.util.Locale

/**
 * Keeps Noobie connected and talking while the screen is off or the phone is in a pocket.
 * Shows a notification while running (Android requires this).
 * Started when you connect to a wheel; stopped when you tap Disconnect.
 */
class RideService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null
    private val alerts = RideAlerts()
    private var lastNotificationMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        Voice.init(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification("Connecting to your wheel…"),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
        )
        if (loop == null) {
            loop = scope.launch {
                while (isActive) {
                    tick()
                    delay(500)
                }
            }
        }
        // If Android kills us, don't restart on our own: the rider reconnects in the app.
        return START_NOT_STICKY
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val data = WheelLink.wheelData.value
        val status = WheelLink.status.value
        val fresh = data != null && status.state == LinkState.CONNECTED && now - data.updatedAtMs < 2_000

        alerts.evaluate(now, data, fresh, phoneBattery(), SettingsStore.settings.value)
            .forEach { Voice.speak(it.text, it.urgent) }

        if (now - lastNotificationMs >= 2_000) {
            lastNotificationMs = now
            val text = when {
                fresh && data != null -> String.format(
                    Locale.US, "%s · %.1f mph · battery %d%%",
                    status.deviceName, data.speedKmh * RideAlerts.MILES_PER_KM, data.batteryPercent,
                )
                status.state == LinkState.RECONNECTING -> "Wheel connection lost · reconnecting…"
                else -> "Waiting for wheel data…"
            }
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun phoneBattery(): Int =
        getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 } ?: -1

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Riding", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while Noobie is connected to your wheel"
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Noobie.org")
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "riding"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, RideService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RideService::class.java))
        }
    }
}
