package org.noobie.app.trips

import java.time.Instant
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One saved second of a trip. Any value can be null (no GPS fix, no wheel connected).
 * Stored in metric, like everything else inside Noobie.
 */
data class TripPoint(
    val timeMs: Long,
    val lat: Double? = null,
    val lon: Double? = null,
    val altM: Double? = null,
    val gpsSpeedKmh: Double? = null,
    val accuracyM: Double? = null,
    val wheelSpeedKmh: Double? = null,
    val batteryPct: Int? = null,
    val voltage: Double? = null,
    val currentA: Double? = null,
    val loadPct: Int? = null,
    val tempC: Double? = null,
    val wheelTotalKm: Double? = null,
    /** Bluetooth name of the wheel (e.g. "V9-E00055CC"); null in trips from before Dec 3, 2026. */
    val wheelName: String? = null,
    /** Speed correction that was applied to wheel speed and distance in this row (1.0 = none). */
    val speedFactor: Double? = null,
) {
    /** True when this point has a GPS position good enough to draw on a map. */
    val goodFix: Boolean
        get() = lat != null && lon != null && (accuracyM == null || accuracyM <= TripFile.MAX_ACCURACY_M)

    /** The wheel says it's standing still. GPS still wanders a few metres then, which isn't movement. */
    val parked: Boolean
        get() = wheelSpeedKmh != null && wheelSpeedKmh < TripFile.PARKED_KMH
}

/** What a finished (or in-progress) trip adds up to. */
data class TripSummary(
    val startMs: Long = 0,
    val endMs: Long = 0,
    val ridingSec: Long = 0,
    /** Best distance: the wheel's odometer if connected, otherwise GPS. */
    val distanceKm: Double = 0.0,
    val gpsDistanceKm: Double = 0.0,
    val wheelDistanceKm: Double = 0.0,
    val topSpeedKmh: Double = 0.0,
    val batteryStart: Int? = null,
    val batteryEnd: Int? = null,
    val maxLoad: Int? = null,
    val maxTempC: Double? = null,
    val points: Int = 0,
    val routePoints: Int = 0,
    /** Which wheel was ridden ("" = not recorded; trips from before Dec 3, 2026). */
    val wheelName: String = "",
    /** Real ÷ wheel speed measured from good GPS during this trip (1.0 = not enough GPS). */
    val speedCalibration: Double = 1.0,
    /** Seconds of good GPS the calibration is based on. */
    val calibrationSeconds: Int = 0,
    /** Quickest standing start to 20 mph (32.19 km/h) in this trip, seconds; null = none. */
    val best0to20mphSec: Double? = null,
    /** Quickest standing start to 30 km/h, seconds; null = none. */
    val best0to30kmhSec: Double? = null,
    /** Energy taken from the battery (volts × amps over time), Wh; null = wheel doesn't report current. */
    val energyWh: Double? = null,
) {
    /** Watt-hours per km ridden; null if unknown. */
    val whPerKm: Double? get() = energyWh?.takeIf { distanceKm >= 1.0 }?.let { it / distanceKm }

    /**
     * Rough battery size from this trip: energy used ÷ fraction of battery used. Only for trips
     * that used at least 15 % (shorter ones are too noisy). Noobie's battery % is estimated from
     * voltage, so treat this as a trend to compare between similar rides, not an exact number.
     */
    val capacityEstimateWh: Double?
        get() {
            val a = batteryStart ?: return null
            val b = batteryEnd ?: return null
            val e = energyWh ?: return null
            val used = a - b
            // A full battery reads 100 % for a while before it really drops, so rides that start
            // at 99-100 % would make the battery look far bigger than it is (Dec 2, 2026: 2171 Wh).
            if (a >= 99) return null
            return if (used >= TripFile.MIN_PERCENT_FOR_CAPACITY) e / (used / 100.0) else null
        }

    val durationSec: Long get() = max(0L, (endMs - startMs) / 1000)
    val avgRidingSpeedKmh: Double get() = if (ridingSec > 0) distanceKm / (ridingSec / 3600.0) else 0.0
    val hasRoute: Boolean get() = routePoints >= 2
}

/**
 * Adds up a trip one point at a time. Used live while recording and when reading a saved trip,
 * so both always agree.
 */
class TripAccumulator {
    private var first: TripPoint? = null
    private var last: TripPoint? = null
    private var lastFix: TripPoint? = null
    private var firstWheelKm: Double? = null
    private var lastWheelKm: Double? = null
    private var gpsKm = 0.0
    private var ridingMs = 0L
    private var top = 0.0
    private var batteryStart: Int? = null
    private var batteryEnd: Int? = null
    private var maxLoad: Int? = null
    private var maxTemp: Double? = null
    private var count = 0
    private var routeCount = 0
    private var wheelName = ""
    // Free spin: the tyre spinning in the air (wheel lifted with the power on).
    private var prevWheelSpeed: Double? = null
    private var prevWheelMs = 0L
    private var spinning = false
    private var spinKm = 0.0
    /** Real ÷ wheel speed, one per second of good GPS while moving steadily. */
    private val speedRatios = ArrayList<Double>()
    // Standing-start runs: time of the last moment the wheel was (nearly) standing still.
    private var standingMs: Long? = null
    private var launch20Done = false
    private var launch30Done = false
    private var best20: Double? = null
    private var best30: Double? = null
    // Energy
    private var energyWs = 0.0
    private var energySeen = false
    // Distance from corrected wheel speed (Dec 8, 2026: the S18's odometer read 3–3.6 % short of GPS
    // on every ride with good GPS, the V9's 2 % short; corrected speed matched GPS within 1 %).
    private var speedKm = 0.0
    private var speedSteps = 0

    /** Returns true if this point added a new spot to the route (for live map drawing). */
    fun add(p: TripPoint): Boolean {
        count++
        if (first == null) first = p
        val prev = last
        last = p
        val spunBefore = spinning

        // Free spin: no rider can gain 15 km/h in a second, but a lifted tyre can (Dec 3, 2026:
        // 0 → 52 km/h in 1 s while parked, load 100 %). Those seconds don't count for top speed,
        // highest load, riding time or distance. It ends when the tyre slows below 5 km/h.
        p.wheelSpeedKmh?.let { sp ->
            val ps = prevWheelSpeed
            if (ps != null && p.timeMs - prevWheelMs <= 2_500L && sp - ps > TripFile.SPIN_JUMP_KMH) spinning = true
            if (sp < TripFile.SPIN_END_KMH) spinning = false
            prevWheelSpeed = sp
            prevWheelMs = p.timeMs
        }

        // Riding time: seconds while moving faster than 3 km/h (gaps over 5 s don't count).
        val speed = p.wheelSpeedKmh ?: p.gpsSpeedKmh ?: 0.0
        if (prev != null && !spinning) {
            val dt = min(p.timeMs - prev.timeMs, 5_000L)
            if (dt > 0 && speed > TripFile.MOVING_KMH) ridingMs += dt
        }
        if (!spinning) top = max(top, speed)

        // Standing-start runs (0–20 mph and 0–30 km/h), from wheel speed, ignoring free spins.
        p.wheelSpeedKmh?.let { sp ->
            if (spinning) {
                standingMs = null
            } else if (sp < TripFile.STANDING_KMH) {
                standingMs = p.timeMs
                launch20Done = false
                launch30Done = false
            } else {
                val start = standingMs
                val ps = prev?.wheelSpeedKmh
                if (start != null && ps != null && prev != null) {
                    fun crossing(target: Double): Double? {
                        if (sp < target || ps >= target || sp <= ps) return null
                        val tCross = prev.timeMs + (target - ps) / (sp - ps) * (p.timeMs - prev.timeMs)
                        val sec = (tCross - start) / 1000.0
                        return sec.takeIf { it > 0 && it <= TripFile.LAUNCH_MAX_SEC }
                    }
                    if (!launch30Done) crossing(TripFile.KMH_30)?.let { best30 = min(best30 ?: it, it); launch30Done = true }
                    if (!launch20Done) crossing(TripFile.KMH_20MPH)?.let { best20 = min(best20 ?: it, it); launch20Done = true }
                }
            }
        }

        // Energy: volts × amps, second by second (regen counts back in). Gaps over 5 s don't count.
        val v = p.voltage
        val a = p.currentA
        if (v != null && a != null && prev != null && prev.voltage != null && prev.currentA != null) {
            val dt = min(p.timeMs - prev.timeMs, 5_000L) / 1000.0
            if (dt > 0) {
                energyWs += v * a * dt
                energySeen = true
            }
        }

        // Distance: corrected wheel speed × time, second by second. Where speed can't be used (a gap
        // over 5 s, or a wheel whose speed hasn't been checked against GPS yet), the odometer fills in.
        if (prev != null && !spinning && !spunBefore) {
            val dt = p.timeMs - prev.timeMs
            val sp = p.wheelSpeedKmh
            val ps = prev.wheelSpeedKmh
            val corrected = p.speedFactor?.let { it != 1.0 } == true
            if (dt in 1..TripFile.SPEED_GAP_MS && sp != null && ps != null && corrected) {
                speedKm += (sp + ps) / 2.0 * dt / 3_600_000.0
                speedSteps++
            } else {
                val a0 = prev.wheelTotalKm
                val a1 = p.wheelTotalKm
                if (a0 != null && a1 != null && a1 > a0 && a1 - a0 < TripFile.MAX_ODO_STEP_KM) speedKm += a1 - a0
            }
        }

        p.wheelTotalKm?.let {
            if (firstWheelKm == null) firstWheelKm = it
            val before = lastWheelKm
            if (spinning && before != null && it > before) spinKm += it - before
            lastWheelKm = it
        }
        p.batteryPct?.let {
            if (batteryStart == null) batteryStart = it
            batteryEnd = it
        }
        if (!spinning) p.loadPct?.let { maxLoad = max(maxLoad ?: it, it) }
        p.tempC?.let { maxTemp = max(maxTemp ?: it, it) }
        p.wheelName?.takeIf { it.isNotEmpty() }?.let { wheelName = it }

        // Speed calibration: compare GPS speed with the wheel's own (uncorrected) speed.
        val gps = p.gpsSpeedKmh
        val wheel = p.wheelSpeedKmh?.let { it / (p.speedFactor ?: 1.0) }
        if (gps != null && wheel != null && wheel > CAL_MIN_KMH && gps > CAL_MIN_KMH * 0.6 &&
            (p.accuracyM ?: 99.0) <= CAL_MAX_ACCURACY_M
        ) {
            speedRatios.add(gps / wheel)
        }

        // GPS distance with a jitter filter: only count moves of 5 m or more.
        if (!p.goodFix) return false
        val fix = lastFix
        if (fix == null) {
            lastFix = p
            routeCount++
            return true
        }
        // GPS dropped out for a while: start a new piece instead of a straight line across the gap
        // (Dec 3, 2026: a 30-minute gap was counted as one 0.46 mi jump).
        if (p.timeMs - fix.timeMs > TripFile.GPS_GAP_MS) {
            lastFix = p
            routeCount++
            return true
        }
        // Parked: ignore the GPS wander (Dec 8, 2026: 42 m of "movement" while charging indoors),
        // but keep the last fix fresh so a long stop doesn't count as a GPS gap.
        if (p.parked) {
            lastFix = fix.copy(timeMs = p.timeMs)
            return false
        }
        val km = TripFile.haversineKm(fix.lat!!, fix.lon!!, p.lat!!, p.lon!!)
        if (km * 1000 >= TripFile.MIN_MOVE_M) {
            gpsKm += km
            lastFix = p
            routeCount++
            return true
        }
        return false
    }

    fun summary(): TripSummary {
        val wheelKm = max(0.0, (lastWheelKm ?: 0.0) - (firstWheelKm ?: 0.0) - spinKm)
        return TripSummary(
            startMs = first?.timeMs ?: 0,
            endMs = last?.timeMs ?: 0,
            ridingSec = ridingMs / 1000,
            distanceKm = when {
                speedSteps > 0 && speedKm > 0.0 -> speedKm
                wheelKm > 0.0 -> wheelKm
                else -> gpsKm
            },
            gpsDistanceKm = gpsKm,
            wheelDistanceKm = wheelKm,
            topSpeedKmh = top,
            batteryStart = batteryStart,
            batteryEnd = batteryEnd,
            maxLoad = maxLoad,
            maxTempC = maxTemp,
            points = count,
            routePoints = routeCount,
            wheelName = wheelName,
            speedCalibration = if (speedRatios.isEmpty()) 1.0 else speedRatios.sorted()[speedRatios.size / 2],
            calibrationSeconds = speedRatios.size,
            best0to20mphSec = best20,
            best0to30kmhSec = best30,
            energyWh = if (energySeen) max(0.0, energyWs / 3600.0) else null,
        )
    }

    companion object {
        /** Only compare speeds above this (km/h): GPS speed is poor when slow. */
        const val CAL_MIN_KMH = 12.0
        /** Only use GPS fixes this accurate (metres). */
        const val CAL_MAX_ACCURACY_M = 10.0
    }
}

/**
 * The trip file format: one CSV file per trip, one row per second.
 * CSV opens in any spreadsheet, so it is also the CSV export.
 */
object TripFile {
    const val HEADER =
        "time_ms,lat,lon,alt_m,gps_speed_kmh,gps_accuracy_m,wheel_speed_kmh," +
            "battery_pct,voltage_v,current_a,load_pct,temp_c,wheel_total_km,wheel,speed_factor"

    const val MAX_ACCURACY_M = 30.0
    const val MIN_MOVE_M = 5.0
    const val MOVING_KMH = 3.0
    /** A wheel-speed rise bigger than this (km/h) within a second = tyre spinning in the air. */
    const val SPIN_JUMP_KMH = 15.0
    /** A free spin is over once the tyre is below this (km/h). */
    const val SPIN_END_KMH = 5.0
    /** No GPS distance is counted across a gap longer than this (ms). */
    const val GPS_GAP_MS = 10_000L
    /** Below this (km/h) the wheel counts as standing still, for standing-start runs. */
    const val STANDING_KMH = 2.0
    const val KMH_20MPH = 32.18688
    const val KMH_30 = 30.0
    /** A "standing start" that takes longer than this (s) wasn't a real run. */
    const val LAUNCH_MAX_SEC = 20.0
    /** Speed × time is only trusted across gaps up to this long (ms); longer gaps use the odometer. */
    const val SPEED_GAP_MS = 5_000L
    /** Below this wheel speed (km/h) the wheel counts as parked, and GPS movement is ignored. */
    const val PARKED_KMH = 2.0
    /** An odometer jump bigger than this (km) between two rows is a glitch, not riding. */
    const val MAX_ODO_STEP_KM = 5.0
    /** A trip must use this much battery (%) for a battery-size estimate. */
    const val MIN_PERCENT_FOR_CAPACITY = 15

    fun row(p: TripPoint): String = listOf(
        p.timeMs.toString(),
        f(p.lat, 6), f(p.lon, 6), f(p.altM, 1), f(p.gpsSpeedKmh, 2), f(p.accuracyM, 1),
        f(p.wheelSpeedKmh, 2), p.batteryPct?.toString() ?: "", f(p.voltage, 2), f(p.currentA, 2),
        p.loadPct?.toString() ?: "", f(p.tempC, 2), f(p.wheelTotalKm, 3),
        p.wheelName?.replace(",", " ") ?: "", f(p.speedFactor, 4),
    ).joinToString(",")

    fun parse(lines: List<String>): List<TripPoint> =
        lines.asSequence()
            .filter { it.isNotBlank() && !it.startsWith("time_ms") }
            .mapNotNull { line ->
                val c = line.split(",")
                if (c.size < 13) return@mapNotNull null
                val time = c[0].toLongOrNull() ?: return@mapNotNull null
                TripPoint(
                    timeMs = time,
                    lat = c[1].toDoubleOrNull(), lon = c[2].toDoubleOrNull(), altM = c[3].toDoubleOrNull(),
                    gpsSpeedKmh = c[4].toDoubleOrNull(), accuracyM = c[5].toDoubleOrNull(),
                    wheelSpeedKmh = c[6].toDoubleOrNull(), batteryPct = c[7].toIntOrNull(),
                    voltage = c[8].toDoubleOrNull(), currentA = c[9].toDoubleOrNull(),
                    loadPct = c[10].toIntOrNull(), tempC = c[11].toDoubleOrNull(),
                    wheelTotalKm = c[12].toDoubleOrNull(),
                    wheelName = c.getOrNull(13)?.takeIf { it.isNotEmpty() },
                    speedFactor = c.getOrNull(14)?.toDoubleOrNull(),
                )
            }
            .toList()

    fun summarize(points: List<TripPoint>): TripSummary =
        TripAccumulator().apply { points.forEach { add(it) } }.summary()

    /** GPX 1.1 track, for importing into Strava, Google Earth, OsmAnd, etc. */
    fun toGpx(points: List<TripPoint>, name: String): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Noobie.org\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("  <trk><name>").append(escape(name)).append("</name><trkseg>\n")
        points.filter { it.goodFix }.forEach { p ->
            sb.append("    <trkpt lat=\"").append(f(p.lat, 6)).append("\" lon=\"").append(f(p.lon, 6)).append("\">")
            p.altM?.let { sb.append("<ele>").append(f(it, 1)).append("</ele>") }
            sb.append("<time>").append(Instant.ofEpochMilli(p.timeMs)).append("</time></trkpt>\n")
        }
        sb.append("  </trkseg></trk>\n</gpx>\n")
        return sb.toString()
    }

    /** Distance between two GPS points in km (great-circle). */
    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0088
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(min(1.0, a)))
    }

    private fun f(v: Double?, decimals: Int): String =
        v?.let { String.format(Locale.US, "%.${decimals}f", it) } ?: ""

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
