package org.noobie.app.trips

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.ble.WheelLink
import java.io.File

/** Hazards saved on the phone (files/hazards.csv). See [Hazard]. */
object HazardStore {

    private val _hazards = MutableStateFlow<List<Hazard>>(emptyList())
    val hazards: StateFlow<List<Hazard>> = _hazards.asStateFlow()
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "hazards.csv")

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val f = file(context)
        _hazards.value = if (f.exists()) HazardFile.parse(f.readLines()) else emptyList()
    }

    private fun save(context: Context, list: List<Hazard>) {
        _hazards.value = list
        file(context).writeText(HazardFile.HEADER + "\n" + list.joinToString("") { HazardFile.row(it) + "\n" })
    }

    /**
     * Marks a hazard where you are now. Uses the trip's GPS if it's fresh, otherwise the phone's
     * last GPS fix from the past minute. Returns null if there's no recent enough position.
     */
    fun markHere(context: Context): Hazard? {
        load(context)
        val loc = bestLocation(context) ?: return null
        val h = Hazard(
            timeMs = System.currentTimeMillis(),
            lat = loc.latitude,
            lon = loc.longitude,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy.toDouble() else null,
            wheel = WheelLink.wheelData.value?.wheelName ?: "",
        )
        // Marking the same pothole again just moves the dot to the newer position.
        val others = _hazards.value.filter {
            TripFile.haversineKm(it.lat, it.lon, h.lat, h.lon) * 1000 > HazardWatch.SAME_SPOT_M
        }
        save(context, others + h)
        return h
    }

    fun deleteLast(context: Context) {
        load(context)
        val list = _hazards.value
        if (list.isNotEmpty()) save(context, list.sortedBy { it.timeMs }.dropLast(1))
    }

    fun clearAll(context: Context) {
        load(context)
        save(context, emptyList())
    }

    /** For the trip backup zip. */
    fun backupFile(context: Context): File? = file(context).takeIf { it.exists() }

    @SuppressLint("MissingPermission")
    private fun bestLocation(context: Context): Location? {
        val now = System.currentTimeMillis()
        LocationTracker.location.value?.takeIf { now - it.time < 10_000 }?.let { return it }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) return null
        return try {
            context.getSystemService(LocationManager::class.java)
                ?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?.takeIf { now - it.time < 60_000 }
        } catch (_: Exception) {
            null
        }
    }
}
