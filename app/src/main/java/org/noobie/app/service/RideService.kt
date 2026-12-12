package org.noobie.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import org.noobie.app.MainActivity
import org.noobie.app.alerts.RideAlerts
import org.noobie.app.alerts.RideState
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.alerts.Sos
import org.noobie.app.alerts.Charging
import org.noobie.app.alerts.Guard
import org.noobie.app.trips.HazardStore
import org.noobie.app.trips.HazardWatch
import org.noobie.app.trips.PlannedRoute
import org.noobie.app.trips.Maintenance
import org.noobie.app.trips.MaintenanceStore
import org.noobie.app.trips.ChargeHistoryStore
import org.noobie.app.alerts.Voice
import org.noobie.app.ble.StickLink
import org.noobie.app.ble.WheelLink
import org.noobie.app.ble.WheelLink.LinkState
import org.noobie.app.trips.LocationTracker
import org.noobie.app.trips.TripPoint
import org.noobie.app.trips.TripRecorder
import org.noobie.app.trips.TripStore
import org.noobie.app.trips.TripSummary
import org.noobie.app.wheel.Units
import java.util.Locale

/**
 * Keeps Noobie connected, talking and recording while the screen is off or the phone is in a pocket.
 * Shows a notification while running (Android requires this).
 *
 * Runs while a wheel is connected OR a trip is recording; stops itself when neither is true.
 */
class RideService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null
    private val alerts = RideAlerts()
    private var lastNotificationMs = 0L
    private var lastRecordMs = 0L
    private var wasFresh = false
    /** "GPS signal lost" was said and GPS hasn't come back yet. */
    private var gpsLostSaid = false
    private val hazardWatch = HazardWatch()
    private var idleSinceMs = 0L
    private var lastModelSaveMs = 0L
    /** When "Maintenance due" was last said, per wheel (at most every 6 hours). */
    private val maintSaidMs = HashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        Voice.init(this)
        WheelLink.init(this)
        Sos.init(this)
        Guard.init(this)
        HazardStore.load(this)
        PlannedRoute.load(this)
        MaintenanceStore.load(this)
        ChargeHistoryStore.load(this)
        StickLink.start(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_START_TRIP -> startTrip()
            ACTION_STOP_TRIP -> stopTrip()
        }
        if (loop == null) {
            loop = scope.launch {
                while (isActive) {
                    // Safety net (Dec 12, 2026): one unexpected error must never stop the loop,
                    // or every alert (charging, guard, riding) would go quiet until a restart.
                    try {
                        tick()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.e("Noobie", "Ride service check failed; carrying on", e)
                    }
                    delay(500.milliseconds)
                }
            }
        }
        // If Android kills us, don't restart on our own: the rider restarts in the app.
        return START_NOT_STICKY
    }

    /**
     * Android 14+ only allows each foreground "type" if its permission is granted,
     * so we only ask for the types we're allowed: Bluetooth and/or location.
     */
    private fun goForeground(): Boolean {
        var types = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (hasBluetoothPermission()) types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (LocationTracker.hasPermission(this)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (types == 0) return false
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification("Starting…"), types)
        return true
    }

    private fun hasBluetoothPermission() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    // ---------------- Trips ----------------

    private fun startTrip() {
        if (TripRecorder.state.value.recording) return
        val now = System.currentTimeMillis()
        TripRecorder.start(TripStore.dir(this), now)
        lastRecordMs = 0L
        gpsLostSaid = false
        // A new trip gets a fresh preflight limit with the latest battery reading.
        alerts.resetPreflight()
        val gpsWanted = SettingsStore.settings.value.gpsRoute
        val gpsStarted = gpsWanted && LocationTracker.start(this)
        val message = when {
            !gpsWanted -> "Trip started."
            gpsStarted && LocationTracker.gpsEnabled(this) -> "Trip started. Recording your route."
            gpsStarted -> "Trip started. Location is turned off on this phone, so no route."
            else -> "Trip started. No location permission, so no route."
        }
        if (SettingsStore.settings.value.voiceOn) Voice.speak(message)
    }

    private fun stopTrip() {
        val summary = TripRecorder.stop()
        LocationTracker.stop()
        // Learn how far this wheel's speedometer is off, from this ride's GPS (needs about 2 min).
        summary?.takeIf { it.wheelName.isNotEmpty() && it.calibrationSeconds >= 60 }?.let {
            SettingsStore.addSpeedCalibration(it.wheelName, it.speedCalibration, it.calibrationSeconds)
        }
        if (SettingsStore.settings.value.voiceOn) {
            Voice.speak(if (summary == null) "Trip too short, not saved." else "Trip saved. " + spoken(summary))
        }
    }

    private fun spoken(s: TripSummary): String {
        val metric = SettingsStore.settings.value.metric
        val dist = Units.distance(s.distanceKm, metric)
        val minutes = s.durationSec / 60
        return String.format(Locale.US, "%.1f %s, %d minutes.", dist, Units.distanceWords(metric), minutes)
    }

    // ---------------- Every half second ----------------

    private fun tick() {
        val now = System.currentTimeMillis()
        val data = WheelLink.wheelData.value
        val status = WheelLink.status.value
        val settings = SettingsStore.settings.value
        val fresh = data != null && status.state == LinkState.CONNECTED && now - data.updatedAtMs < 2_000
        val recording = TripRecorder.state.value.recording

        // Auto-start a trip the first time fresh wheel data arrives (if the rider turned it on).
        if (fresh && !wasFresh && settings.autoStartTrip && !recording) startTrip()
        wasFresh = fresh

        // "Hazard ahead": warn when riding up to a spot you marked.
        if (fresh && settings.voiceOn) {
            LocationTracker.location.value?.takeIf { now - it.time < 5_000 }?.let { l ->
                hazardWatch.check(l.latitude, l.longitude, data!!.speedKmh, HazardStore.hazards.value)
                    ?.let { Voice.speak("Hazard ahead.", urgent = true) }
            }
        }

        // Maintenance due: say it once after connecting, while standing still (not while riding).
        if (fresh && settings.voiceOn && data!!.wheelName.isNotEmpty() && data.speedKmh < 3.0) {
            val w = data.wheelName
            if (now - (maintSaidMs[w] ?: 0L) > MAINT_REPEAT_MS) {
                maintSaidMs[w] = now
                Maintenance.spoken(MaintenanceStore.due(this, w, data.totalKm.takeIf { it > 0 }, now))
                    ?.let { Voice.speak(it) }
            }
        }

        // Charging screen and anti-theft guard
        Charging.update(now, data, fresh)
        Guard.update(now, data, fresh)

        // Voice alerts
        alerts.evaluate(now, data, fresh, phoneBattery(), settings)
            .forEach { Voice.speak(it.text, it.urgent) }

        // GPS watch while recording: retry when fixes stop, and tell the rider once.
        if (recording && LocationTracker.running) {
            LocationTracker.keepAlive(now)
            val gpsAge = LocationTracker.fixAgeMs(now)
            val moving = fresh && (data?.speedKmh ?: 0.0) > 8.0
            if (!gpsLostSaid && moving && gpsAge > GPS_LOST_MS) {
                gpsLostSaid = true
                if (settings.voiceOn) Voice.speak("GPS signal lost. Still recording the wheel.")
            } else if (gpsLostSaid && gpsAge < 3_000) {
                gpsLostSaid = false
                if (settings.voiceOn) Voice.speak("GPS back.")
            }
        }
        RideState.setTripLimit(if (settings.preflightLimit) alerts.tripLimitKmh else null)

        // Trip recording: one row per second
        if (TripRecorder.state.value.recording && now - lastRecordMs >= 1_000) {
            lastRecordMs = now
            val loc = LocationTracker.location.value?.takeIf { now - it.time < 5_000 }
            val d = if (fresh) data else null
            TripRecorder.record(
                TripPoint(
                    timeMs = now,
                    lat = loc?.latitude,
                    lon = loc?.longitude,
                    altM = loc?.takeIf { it.hasAltitude() }?.altitude,
                    gpsSpeedKmh = loc?.takeIf { it.hasSpeed() }?.speed?.let { it * 3.6 },
                    accuracyM = loc?.takeIf { it.hasAccuracy() }?.accuracy?.toDouble(),
                    wheelSpeedKmh = d?.speedKmh,
                    batteryPct = d?.batteryPercent,
                    voltage = d?.voltage,
                    currentA = d?.currentA,
                    loadPct = d?.loadPercent?.takeIf { it >= 0 },
                    tempC = d?.temperatureC,
                    wheelTotalKm = d?.totalKm,
                    wheelName = data?.wheelName?.takeIf { it.isNotEmpty() },
                    speedFactor = d?.speedFactor,
                )
            )
        }

        // Save what the Safe speed model learned, every 30 s while connected
        if (fresh && now - lastModelSaveMs >= 30_000) {
            lastModelSaveMs = now
            WheelLink.saveModel()
        }

        // Notification text, every 2 s
        if (now - lastNotificationMs >= 2_000) {
            lastNotificationMs = now
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(notificationText(fresh, status.deviceName, status.state)))
        }

        // Nothing to do (no wheel, no trip) for 5 s: stop the service.
        val idle = status.state == LinkState.DISCONNECTED && !TripRecorder.state.value.recording
        if (idle) {
            if (idleSinceMs == 0L) idleSinceMs = now
            if (now - idleSinceMs > 5_000) stopSelf()
        } else {
            idleSinceMs = 0L
        }
    }

    private fun notificationText(fresh: Boolean, wheel: String, state: LinkState): String {
        val data = WheelLink.wheelData.value
        val trip = TripRecorder.state.value
        val metric = SettingsStore.settings.value.metric
        val wheelPart = when {
            fresh && data != null -> String.format(
                Locale.US, "%s · %.1f %s · %d%%",
                wheel, Units.speed(data.speedKmh, metric), Units.speedUnit(metric), data.batteryPercent,
            )
            state == LinkState.RECONNECTING -> "Wheel connection lost · reconnecting…"
            state == LinkState.DISCONNECTED -> "No wheel"
            else -> "Waiting for wheel data…"
        }
        return if (trip.recording) {
            String.format(
                Locale.US, "Recording trip · %.2f %s · %s",
                Units.distance(trip.summary.distanceKm, metric), Units.distanceUnit(metric), wheelPart,
            )
        } else {
            wheelPart
        }
    }

    private fun phoneBattery(): Int =
        getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 } ?: -1

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Riding", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while Noobie is connected to your wheel or recording a trip"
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
            .setContentTitle("Noobie")
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onDestroy() {
        Guard.disarm()
        StickLink.stop()
        WheelLink.saveModel()
        RideState.setTripLimit(null)
        // If Android or the rider stops us mid-trip, save what we have.
        if (TripRecorder.state.value.recording) TripRecorder.stop()
        LocationTracker.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "riding"
        private const val NOTIFICATION_ID = 1
        /** Say "GPS signal lost" after this long without a fix while riding. */
        private const val GPS_LOST_MS = 30_000L
        private const val MAINT_REPEAT_MS = 6 * 60 * 60_000L
        private const val ACTION_START_TRIP = "org.noobie.app.START_TRIP"
        private const val ACTION_STOP_TRIP = "org.noobie.app.STOP_TRIP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, RideService::class.java))
        }

        fun startTrip(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, RideService::class.java).setAction(ACTION_START_TRIP),
            )
        }

        fun stopTrip(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, RideService::class.java).setAction(ACTION_STOP_TRIP),
            )
        }

        @Suppress("unused")
        fun stop(context: Context) {
            context.stopService(Intent(context, RideService::class.java))
        }
    }
}
