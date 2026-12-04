package org.noobie.app.trips

/**
 * Hazards the rider marked (pothole, glass, bad crack...): a hold of the Noobie Stick's front
 * button, or "Mark hazard here" on the Map tab. Saved on the phone only (hazards.csv),
 * shown as orange dots on the map, and Noobie says "Hazard ahead" when you ride up to one.
 */
data class Hazard(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Double? = null,
    val wheel: String = "",
)

object HazardFile {
    const val HEADER = "time_ms,lat,lon,accuracy_m,wheel"

    fun row(h: Hazard): String = listOf(
        h.timeMs.toString(),
        String.format(java.util.Locale.US, "%.6f", h.lat),
        String.format(java.util.Locale.US, "%.6f", h.lon),
        h.accuracyM?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "",
        h.wheel.replace(",", " "),
    ).joinToString(",")

    fun parse(lines: List<String>): List<Hazard> = lines
        .filter { it.isNotBlank() && !it.startsWith("time_ms") }
        .mapNotNull { line ->
            val c = line.split(",")
            if (c.size < 3) return@mapNotNull null
            Hazard(
                timeMs = c[0].toLongOrNull() ?: return@mapNotNull null,
                lat = c[1].toDoubleOrNull() ?: return@mapNotNull null,
                lon = c[2].toDoubleOrNull() ?: return@mapNotNull null,
                accuracyM = c.getOrNull(3)?.toDoubleOrNull(),
                wheel = c.getOrNull(4) ?: "",
            )
        }
}

/**
 * Decides when to say "Hazard ahead". Warns once per hazard when you come within [warnM]
 * while moving, and not again for that hazard until you've been 150 m away from it
 * (so circling a parking lot doesn't repeat it every few seconds).
 */
class HazardWatch(private val warnM: Double = WARN_M) {
    private val warned = HashSet<Long>()

    /** Returns the hazard to warn about now, if any. */
    fun check(lat: Double, lon: Double, speedKmh: Double, hazards: List<Hazard>): Hazard? {
        var hit: Hazard? = null
        for (h in hazards) {
            val m = TripFile.haversineKm(lat, lon, h.lat, h.lon) * 1000
            if (m > REARM_M) warned.remove(h.timeMs)
            if (speedKmh >= MIN_SPEED_KMH && m <= warnM && h.timeMs !in warned && hit == null) {
                warned.add(h.timeMs)
                hit = h
            }
        }
        return hit
    }

    companion object {
        /** Warn this far away (m): about 5 seconds' notice at 25 mph. */
        const val WARN_M = 60.0
        const val REARM_M = 150.0
        const val MIN_SPEED_KMH = 8.0
        /** A new mark this close to an old one (m) replaces it instead of adding a second dot. */
        const val SAME_SPOT_M = 10.0
    }
}
