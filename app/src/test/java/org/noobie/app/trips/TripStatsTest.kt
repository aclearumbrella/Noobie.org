package org.noobie.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class TripStatsTest {
    private val chicago = TimeZone.getTimeZone("America/Chicago")
    private val dec3 = 1_796_320_000_000L      // Dec 3, 2026, midday in Chicago
    private val nov28 = dec3 - 5L * 86_400_000L

    private fun trip(start: Long, km: Double, ridingSec: Long, top: Double, load: Int?, b0: Int?, b1: Int?) =
        TripSummary(startMs = start, endMs = start + ridingSec * 1000, ridingSec = ridingSec, distanceKm = km,
            topSpeedKmh = top, maxLoad = load, batteryStart = b0, batteryEnd = b1)

    @Test fun addsUpTrips() {
        val st = TripStats.of(
            listOf(
                trip(dec3, 13.3, 1780, 41.0, 82, 86, 56),      // today's S18 ride
                trip(dec3 - 3_600_000L, 16.2, 2241, 40.9, 79, 96, 55),
                trip(nov28, 1.0, 200, 20.0, null, 90, 89),     // too short for battery use
            ),
            nowMs = dec3, zone = chicago,
        )
        assertEquals(3, st.trips)
        assertEquals(30.5, st.distanceKm, 0.001)
        assertEquals(16.2, st.longestKm, 0.001)
        assertEquals(41.0, st.topSpeedKmh, 0.001)
        assertEquals(82, st.highestLoad)
        assertEquals(2, st.thisMonthTrips)                    // Nov 28 isn't this month
        assertEquals(29.5, st.thisMonthKm, 0.001)
        assertEquals((30 + 41) / 29.5 * 10, st.batteryPer10Km!!, 0.01)
    }

    @Test fun emptyAndUnknownBattery() {
        assertEquals(0, TripStats.of(emptyList(), dec3).trips)
        assertNull(TripStats.of(listOf(trip(dec3, 10.0, 600, 30.0, null, null, null)), dec3).batteryPer10Km)
    }

    @Test fun routeSplitsAtGpsGapsAndThinsPoints() {
        fun fix(sec: Long, northM: Double) =
            TripPoint(timeMs = sec * 1000, lat = 42.48 + northM / 111_195.0, lon = -88.08, accuracyM = 4.0)
        val pts = (0L..20L).map { fix(it, it * 5.0) } +              // 100 m, a fix every 5 m
            TripPoint(timeMs = 21_000) +                              // no GPS
            (60L..70L).map { fix(it, 2000.0 + (it - 60) * 5.0) }      // 39 s later, far away
        val pieces = TripStats.routePieces(pts, minSpacingM = 15.0)
        assertEquals(2, pieces.size)
        assertEquals(7, pieces[0].size)   // 0, 15, 30 ... 90 m (5 m points thinned to every 15-20 m)
        assertEquals(11, TripStats.routePieces(pts)[1].size)
    }

    // Dec 8, 2026: a trip recorded while charging (no riding) counted as a trip in the totals.
    @Test fun parkedTripsDontCount() {
        val st = TripStats.of(listOf(trip(dec3, 13.3, 1780, 41.0, 82, 86, 56), trip(dec3, 0.0, 0, 0.0, 10, 45, 80)), dec3, chicago)
        assertEquals(1, st.trips)
        assertEquals(1780L, st.longestRidingSec)
    }

    @Test fun parkedGpsWanderIsNotDrawn() {
        fun fix(sec: Long, eastM: Double, kmh: Double) = TripPoint(timeMs = sec * 1000, lat = 42.48, lon = -88.09 + eastM / 82_000.0,
            accuracyM = 4.0, wheelSpeedKmh = kmh)
        val pts = (0L..120L).map { fix(it, if (it % 2 == 0L) 0.0 else 6.0, 0.0) } +   // 2 minutes parked, wandering 6 m
            (121L..180L).map { fix(it, (it - 120) * 5.0, 18.0) }                       // then ride off
        assertEquals(1, TripStats.routePieces(pts).size)          // a long stop isn't a GPS gap
        val s = TripFile.summarize(pts)
        assertEquals(0.295, s.gpsDistanceKm, 0.01)               // only the riding counts
    }
}
