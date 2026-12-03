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
}
