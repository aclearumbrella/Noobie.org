package org.noobie.app.trips

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phone GPS, using Android's built-in LocationManager
 * (no Google Play Services needed, so it stays fully open source and works offline).
 * One fix per second while a trip is recording.
 */
@SuppressLint("MissingPermission") // checked in start()
object LocationTracker {

    private val _location = MutableStateFlow<Location?>(null)
    val location: StateFlow<Location?> = _location.asStateFlow()

    private var manager: LocationManager? = null
    var running = false
        private set
    /** When the last fix arrived (phone clock), or when GPS was started if none yet. */
    @Volatile private var lastFixMs = 0L
    private var lastRestartMs = 0L

    // All four methods written out: older Android (8-10) has no defaults for them.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            _location.value = location
            lastFixMs = System.currentTimeMillis()
        }

        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}

        @Deprecated("Required on Android 8-10")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun gpsEnabled(context: Context): Boolean =
        context.getSystemService(LocationManager::class.java)
            ?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true

    /** Returns false if GPS can't start (no permission or no GPS). */
    fun start(context: Context): Boolean {
        if (running) return true
        if (!hasPermission(context)) return false
        val lm = context.applicationContext.getSystemService(LocationManager::class.java) ?: return false
        if (!lm.allProviders.contains(LocationManager.GPS_PROVIDER)) return false
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
        manager = lm
        running = true
        lastFixMs = System.currentTimeMillis()
        lastRestartMs = lastFixMs
        return true
    }

    /** Milliseconds since the last GPS fix (0 when GPS isn't running). */
    fun fixAgeMs(nowMs: Long): Long = if (running) nowMs - lastFixMs else 0L

    /**
     * Call about once a second while recording. If no fix has arrived for 20 s, ask Android
     * again (at most every 30 s): some phones quietly stop GPS updates when the screen is off.
     */
    fun keepAlive(nowMs: Long) {
        val lm = manager ?: return
        if (!running || nowMs - lastFixMs < STALE_MS || nowMs - lastRestartMs < RESTART_EVERY_MS) return
        lastRestartMs = nowMs
        try {
            lm.removeUpdates(listener)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
        } catch (_: Exception) {
            // Permission taken away mid-ride, or GPS switched off: nothing more we can do.
        }
    }

    private const val STALE_MS = 20_000L
    private const val RESTART_EVERY_MS = 30_000L

    fun stop() {
        manager?.removeUpdates(listener)
        manager = null
        running = false
        _location.value = null
    }
}
