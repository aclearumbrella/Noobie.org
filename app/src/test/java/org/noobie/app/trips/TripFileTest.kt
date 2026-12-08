package org.noobie.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Run in Android Studio: right-click this file > Run 'TripFileTest'. */
class TripFileTest {

    // A straight line heading north: 0.0009 degrees latitude is about 100 m.
    private fun northRide(seconds: Int, metersPerSecond: Double = 5.0, wheel: Boolean = true): List<TripPoint> =
        (0..seconds).map { s ->
            val meters = s * metersPerSecond
            TripPoint(
                timeMs = 1_000_000L + s * 1000L,
                lat = 42.3 + meters / 111_195.0,
                lon = -87.9,
                altM = 200.0,
                gpsSpeedKmh = metersPerSecond * 3.6,
                accuracyM = 5.0,
                wheelSpeedKmh = if (wheel) metersPerSecond * 3.6 else null,
                batteryPct = if (wheel) 95 - s / 100 else null,
                wheelTotalKm = if (wheel) 100.0 + meters / 1000.0 else null,
                loadPct = if (wheel) 30 else null,
                tempC = if (wheel) 20.0 else null,
            )
        }

    @Test
    fun haversineKnownDistance() {
        // 1 degree of latitude is about 111.2 km
        assertEquals(111.19, TripFile.haversineKm(42.0, -87.9, 43.0, -87.9), 0.05)
    }

    @Test
    fun rowAndParseRoundTrip() {
        val p = TripPoint(1234L, 42.123456, -87.654321, 201.5, 18.0, 4.0, 17.5, 88, 79.12, 6.5, 41, 22.25, 99.123)
        val back = TripFile.parse(listOf(TripFile.HEADER, TripFile.row(p)))
        assertEquals(listOf(p), back)
    }

    @Test
    fun emptyValuesStayEmpty() {
        val p = TripPoint(5L)
        val back = TripFile.parse(listOf(TripFile.row(p)))
        assertEquals(listOf(p), back)
        assertFalse(back[0].goodFix)
    }

    @Test
    fun summaryWithWheel() {
        val s = TripFile.summarize(northRide(600))   // 10 minutes at 5 m/s = 3 km
        assertEquals(3.0, s.distanceKm, 0.01)        // wheel odometer
        assertEquals(3.0, s.gpsDistanceKm, 0.02)     // GPS agrees
        assertEquals(600L, s.durationSec)
        assertEquals(600L, s.ridingSec)
        assertEquals(18.0, s.topSpeedKmh, 0.01)
        assertEquals(18.0, s.avgRidingSpeedKmh, 0.1)
        assertEquals(95, s.batteryStart)
        assertEquals(89, s.batteryEnd)
        assertTrue(s.hasRoute)
    }

    @Test
    fun summaryGpsOnly() {
        val s = TripFile.summarize(northRide(300, wheel = false))   // 1.5 km
        assertEquals(1.5, s.distanceKm, 0.02)
        assertEquals(0.0, s.wheelDistanceKm, 0.0001)
        assertEquals(null, s.batteryStart)
    }

    @Test
    fun standingStillGpsJitterIsNotDistance() {
        // Parked for 2 minutes; GPS wanders up to 2 m each second.
        val pts = (0..120).map { s ->
            TripPoint(timeMs = s * 1000L, lat = 42.3 + (s % 3) * 0.00001, lon = -87.9, accuracyM = 6.0, gpsSpeedKmh = 0.0)
        }
        val s = TripFile.summarize(pts)
        assertEquals(0.0, s.gpsDistanceKm, 0.001)
        assertEquals(0L, s.ridingSec)
    }

    @Test
    fun badAccuracyIgnored() {
        val pts = northRide(60, wheel = false).mapIndexed { i, p -> if (i % 2 == 1) p.copy(accuracyM = 80.0) else p }
        val s = TripFile.summarize(pts)
        assertEquals(0.3, s.gpsDistanceKm, 0.02)   // still about 300 m from the good points
        assertEquals(31, s.routePoints)
    }

    @Test
    fun gpxHasTrackPoints() {
        val gpx = TripFile.toGpx(northRide(3), "Test & ride")
        assertTrue(gpx.contains("<name>Test &amp; ride</name>"))
        assertEquals(4, Regex("<trkpt ").findAll(gpx).count())
        assertTrue(gpx.contains("<time>1970-01-01T00:16:40Z</time>"))
    }

    @Test
    fun wheelNameAndSpeedFactorSurviveTheFile() {
        val p = TripPoint(timeMs = 1000, wheelSpeedKmh = 20.0, wheelName = "V9-E00055CC", speedFactor = 0.912)
        val back = TripFile.parse(listOf(TripFile.HEADER, TripFile.row(p))).single()
        assertEquals("V9-E00055CC", back.wheelName)
        assertEquals(0.912, back.speedFactor!!, 1e-9)
        assertEquals("V9-E00055CC", TripFile.summarize(listOf(back)).wheelName)
    }

    @Test
    fun oldTripFilesStillRead() {
        // 13 columns, before Dec 3, 2026
        val old = "1796214406307,,,,,,0.00,100,83.13,0.03,0,27.00,168.730"
        val back = TripFile.parse(listOf(old)).single()
        assertEquals(null, back.wheelName)
        assertEquals("", TripFile.summarize(listOf(back)).wheelName)
    }

    @Test
    fun speedCalibrationFromGps() {
        // Like Sean's V9 ride: the wheel reads about 10 % high.
        val pts = (0 until 200).map { i ->
            TripPoint(timeMs = i * 1000L, wheelSpeedKmh = 30.0, gpsSpeedKmh = 27.36, accuracyM = 4.0, wheelName = "V9")
        }
        val s = TripFile.summarize(pts)
        assertEquals(0.912, s.speedCalibration, 0.001)
        assertEquals(200, s.calibrationSeconds)
    }

    @Test
    fun calibrationUsesUncorrectedWheelSpeed() {
        // Speed already corrected by 0.912 when recorded: the measurement must still be about 0.912.
        val pts = (0 until 200).map { i ->
            TripPoint(timeMs = i * 1000L, wheelSpeedKmh = 27.36, gpsSpeedKmh = 27.36, accuracyM = 4.0, speedFactor = 0.912)
        }
        assertEquals(0.912, TripFile.summarize(pts).speedCalibration, 0.001)
    }

    @Test
    fun calibrationIgnoresPoorGpsAndSlowSpeeds() {
        val pts = listOf(
            TripPoint(timeMs = 0, wheelSpeedKmh = 30.0, gpsSpeedKmh = 20.0, accuracyM = 25.0), // poor fix
            TripPoint(timeMs = 1000, wheelSpeedKmh = 8.0, gpsSpeedKmh = 6.0, accuracyM = 3.0), // too slow
        )
        assertEquals(0, TripFile.summarize(pts).calibrationSeconds)
    }

    @Test
    fun freeSpinDoesNotCountForTopSpeedLoadOrDistance() {
        // Dec 3, 2026: parked, then the lifted tyre spun 0 → 52 km/h in a second (load 100 %).
        var t = 5_000_000L
        var km = 100.0
        val pts = ArrayList<TripPoint>()
        fun add(speed: Double, load: Int) {
            km += speed / 3600.0
            pts.add(TripPoint(timeMs = t, wheelSpeedKmh = speed, loadPct = load, wheelTotalKm = km))
            t += 1000
        }
        repeat(60) { add(30.0, 55) }                 // a real minute of riding
        repeat(5) { add(0.0, 0) }                    // parked
        // Speed and load exactly as recorded (the first tick, 6.3 km/h at 41 %, is before the jump)
        listOf(6.3 to 41, 43.6 to 90, 51.8 to 100, 52.2 to 100, 51.9 to 100, 42.2 to 0, 26.2 to 0, 0.1 to 0)
            .forEach { (sp, load) -> add(sp, load) }
        repeat(5) { add(0.0, 0) }
        val s = TripFile.summarize(pts)
        assertEquals(30.0, s.topSpeedKmh, 0.01)
        assertEquals(55, s.maxLoad)
        assertEquals(0.5, s.wheelDistanceKm, 0.02)   // 60 s at 30 km/h, without the spin
    }

    @Test
    fun hardRealAccelerationIsNotASpin() {
        // Strongest real launch on Dec 3: about 5 km/h per second.
        val pts = (0..10).map { i -> TripPoint(timeMs = 1_000L * i, wheelSpeedKmh = 5.0 * i, loadPct = 40 + i) }
        val s = TripFile.summarize(pts)
        assertEquals(50.0, s.topSpeedKmh, 0.01)
        assertEquals(50, s.maxLoad)
    }

    @Test
    fun noGpsDistanceAcrossALongGap() {
        // Fix, then 30 minutes with no GPS, then a fix 740 m away: not a 740 m ride.
        val a = TripPoint(timeMs = 0L, lat = 42.480881, lon = -88.079469, accuracyM = 3.8)
        val b = TripPoint(timeMs = 1_800_000L, lat = 42.482201, lon = -88.089395, accuracyM = 3.8)
        val s = TripFile.summarize(listOf(a, b))
        assertEquals(0.0, s.gpsDistanceKm, 0.0001)
        assertEquals(2, s.routePoints)
    }

    @Test
    fun standingStartTimesAndEnergy() {
        // Stand, then speed up 3 km/h per second: 30 km/h at 10 s, 20 mph (32.19) at about 10.7 s.
        val pts = ArrayList<TripPoint>()
        var t = 0L
        repeat(5) { pts.add(TripPoint(timeMs = t, wheelSpeedKmh = 0.0, voltage = 80.0, currentA = 0.0)); t += 1000 }
        for (i in 1..15) { pts.add(TripPoint(timeMs = t, wheelSpeedKmh = 3.0 * i, voltage = 80.0, currentA = 10.0)); t += 1000 }
        val s = TripFile.summarize(pts)
        assertEquals(10.0, s.best0to30kmhSec!!, 0.05)
        assertEquals(10.73, s.best0to20mphSec!!, 0.05)
        // 15 s at 800 W = 3.33 Wh
        assertEquals(3.33, s.energyWh!!, 0.05)
    }

    @Test
    fun capacityNeedsFifteenPercentAndNotAFullStart() {
        fun sum(b0: Int, b1: Int) = TripSummary(batteryStart = b0, batteryEnd = b1, energyWh = 336.0, distanceKm = 13.0)
        assertEquals(1120.0, sum(86, 56).capacityEstimateWh!!, 0.5)   // Dec 3 noon S18 ride
        assertEquals(null, sum(100, 70).capacityEstimateWh)          // starts full: unreliable
        assertEquals(null, sum(60, 50).capacityEstimateWh)           // only 10 %
    }

    // Dec 8, 2026: the S18's odometer read about 3 % short of GPS. Once the wheel's speed has been
    // corrected against GPS, distance comes from corrected speed × time instead.
    @Test
    fun distanceComesFromCorrectedSpeed() {
        // 600 s at 5 m/s = 3.0 km, but the odometer only counts 97 % of it.
        val pts = northRide(600).map { it.copy(wheelTotalKm = 100.0 + (it.wheelTotalKm!! - 100.0) * 0.97, speedFactor = 0.937) }
        val s = TripFile.summarize(pts)
        assertEquals(3.0, s.distanceKm, 0.001)
        assertEquals(2.91, s.wheelDistanceKm, 0.001)
    }

    @Test
    fun uncorrectedWheelStillUsesOdometer() {
        val pts = northRide(600).map { it.copy(wheelTotalKm = 100.0 + (it.wheelTotalKm!! - 100.0) * 0.97, speedFactor = 1.0) }
        assertEquals(2.91, TripFile.summarize(pts).distanceKm, 0.001)
    }

    @Test
    fun odometerFillsBluetoothGap() {
        // Drop 60 s of rows in the middle: speed can't cover the gap, the odometer does.
        val pts = northRide(600).map { it.copy(speedFactor = 0.937) }.filterIndexed { i, _ -> i !in 200..259 }
        assertEquals(3.0, TripFile.summarize(pts).distanceKm, 0.001)
    }
}
