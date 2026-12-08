package org.noobie.app.trips

import java.util.Calendar
import java.util.TimeZone

/**
 * Personal statistics across many trips (all wheels, or one wheel).
 * Everything comes from the saved trip files; nothing is uploaded anywhere.
 */
data class TripStats(
    val trips: Int = 0,
    val distanceKm: Double = 0.0,
    val ridingSec: Long = 0,
    val longestKm: Double = 0.0,
    val topSpeedKmh: Double = 0.0,
    val highestLoad: Int? = null,
    val thisMonthKm: Double = 0.0,
    val thisMonthTrips: Int = 0,
    /** Battery points used per 10 km, from trips that know start and end battery (null = unknown). */
    val batteryPer10Km: Double? = null,
    /** Personal records. */
    val best0to20mphSec: Double? = null,
    val best0to30kmhSec: Double? = null,
    val longestRidingSec: Long = 0,
    /** Energy per km over trips that know it; null = wheel doesn't report current. */
    val whPerKm: Double? = null,
    /** Battery-size estimates (Wh), oldest first, from trips that used at least 15 %. */
    val capacityEstimates: List<Double> = emptyList(),
) {
    /** Average of the 3 most recent battery-size estimates (smooths out one odd ride). */
    val capacityRecentWh: Double? get() = capacityEstimates.takeLast(3).takeIf { it.isNotEmpty() }?.average()
    /** Average of the 3 oldest estimates, only when there are at least 6 (so "then" and "now" differ). */
    val capacityEarlyWh: Double? get() = capacityEstimates.takeIf { it.size >= 6 }?.take(3)?.average()

    val avgRidingSpeedKmh: Double get() = if (ridingSec > 0) distanceKm / (ridingSec / 3600.0) else 0.0

    companion object {
        /** Only trips of at least this length count toward battery use (short hops are too noisy). */
        private const val MIN_KM_FOR_BATTERY = 2.0

        /** A trip with less riding than this (e.g. one recorded while charging) is left out of the totals. */
        const val MIN_RIDING_SEC = 30L
        const val MIN_RIDING_KM = 0.1

        /** True if the wheel actually went somewhere on this trip. */
        fun rode(s: TripSummary): Boolean = s.ridingSec >= MIN_RIDING_SEC || s.distanceKm >= MIN_RIDING_KM

        fun of(trips: List<TripSummary>, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): TripStats {
            // Dec 8, 2026: a 2-hour trip recorded while charging counted as a trip with no distance.
            val all = trips.filter { rode(it) }
            if (all.isEmpty()) return TripStats()
            val cal = Calendar.getInstance(zone).apply { timeInMillis = nowMs }
            val year = cal.get(Calendar.YEAR)
            val monthNow = cal.get(Calendar.MONTH)
            fun inThisMonth(ms: Long): Boolean {
                if (ms <= 0) return false
                val c = Calendar.getInstance(zone).apply { timeInMillis = ms }
                return c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == monthNow
            }
            val thisMonth = all.filter { inThisMonth(it.startMs) }
            var usedPts = 0.0
            var usedKm = 0.0
            all.forEach { s ->
                val a = s.batteryStart
                val b = s.batteryEnd
                if (a != null && b != null && a > b && s.distanceKm >= MIN_KM_FOR_BATTERY) {
                    usedPts += a - b
                    usedKm += s.distanceKm
                }
            }
            return TripStats(
                trips = all.size,
                distanceKm = all.sumOf { it.distanceKm },
                ridingSec = all.sumOf { it.ridingSec },
                longestKm = all.maxOf { it.distanceKm },
                topSpeedKmh = all.maxOf { it.topSpeedKmh },
                highestLoad = all.mapNotNull { it.maxLoad }.maxOrNull(),
                thisMonthKm = thisMonth.sumOf { it.distanceKm },
                thisMonthTrips = thisMonth.size,
                batteryPer10Km = if (usedKm > 0) usedPts / usedKm * 10.0 else null,
                best0to20mphSec = all.mapNotNull { it.best0to20mphSec }.minOrNull(),
                best0to30kmhSec = all.mapNotNull { it.best0to30kmhSec }.minOrNull(),
                longestRidingSec = all.maxOf { it.ridingSec },
                whPerKm = all.filter { it.energyWh != null && it.distanceKm >= 1.0 }.let { e ->
                    val km = e.sumOf { it.distanceKm }
                    if (km > 0) e.sumOf { it.energyWh!! } / km else null
                },
                capacityEstimates = all.filter { it.capacityEstimateWh != null }
                    .sortedBy { it.startMs }.map { it.capacityEstimateWh!! },
            )
        }

        /**
         * A trip's GPS route as separate pieces: a new piece starts after a GPS gap, so the map
         * never draws a straight line across a stretch with no GPS. Points closer than
         * [minSpacingM] to the last kept point are skipped (keeps the all-routes map light).
         */
        fun routePieces(points: List<TripPoint>, minSpacingM: Double = 0.0): List<List<Pair<Double, Double>>> {
            val pieces = ArrayList<List<Pair<Double, Double>>>()
            var piece = ArrayList<Pair<Double, Double>>()
            var lastMs = Long.MIN_VALUE
            fun close() {
                if (piece.size >= 2) pieces.add(piece)
                piece = ArrayList()
            }
            for (p in points) {
                if (!p.goodFix) continue
                // Parked: GPS wanders a few metres (Dec 8, 2026 charge trip drew a scribble). Keep the
                // piece going through the stop, but don't draw the wander.
                if (p.parked) {
                    if (piece.isNotEmpty()) lastMs = p.timeMs
                    continue
                }
                if (lastMs != Long.MIN_VALUE && p.timeMs - lastMs > TripFile.GPS_GAP_MS) close()
                lastMs = p.timeMs
                val here = p.lat!! to p.lon!!
                val prev = piece.lastOrNull()
                if (prev != null && minSpacingM > 0 &&
                    TripFile.haversineKm(prev.first, prev.second, here.first, here.second) * 1000 < minSpacingM
                ) continue
                piece.add(here)
            }
            close()
            return pieces
        }
    }
}
