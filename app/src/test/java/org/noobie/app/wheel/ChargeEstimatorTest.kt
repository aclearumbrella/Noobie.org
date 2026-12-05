package org.noobie.app.wheel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeEstimatorTest {
    private fun pct(v: Double) = ((v / 20 - 3.125) * 100).toInt().coerceIn(0, 100)

    @Test fun plugInJumpThenSteadyCharging() {
        val c = ChargeEstimator()
        var t = 0L
        var v = 74.0
        repeat(60) { assertFalse(c.update(t, 0.0, v, 0.0, pct(v)).charging); t += 1000 }   // parked
        v += 0.4                                                                            // charger in
        var e = c.update(t, 0.0, v, null, pct(v))
        assertTrue(e.charging)
        // 3 A charger on ~13 Ah: about 22 % an hour = 4.4 V an hour on 20 cells.
        repeat(20 * 60) { t += 1000; v += 4.4 / 3600; e = c.update(t, 0.0, v, null, pct(v)) }
        assertTrue(e.charging)
        assertEquals(22.0, e.ratePerHour!!, 3.0)
        assertNotNull(e.minutesTo80)
        assertTrue(e.minutesTo90!! > e.minutesTo80!!)
        // Unplugged: voltage sags back.
        v -= 0.5
        e = c.update(t + 1000, 0.0, v, null, pct(v))
        assertFalse(e.charging)
    }

    @Test fun chargingCurrentAlone() {
        val c = ChargeEstimator()
        var e = c.update(0, 0.0, 76.0, -2.0, 70)
        assertFalse(e.charging)
        e = c.update(11_000, 0.0, 76.0, -2.0, 70)
        assertTrue(e.charging)
    }

    @Test fun reboundAfterRideIsNotCharging() {
        // Voltage recovering after a ride: +0.8 V, mostly in the first minute, then slowing.
        val c = ChargeEstimator()
        var e: ChargeEstimator.Estimate? = null
        for (s in 0..900) {
            val v = 73.8 + 0.8 * (1 - Math.exp(-s / 60.0))
            e = c.update(s * 1000L, 0.0, v, 0.1, pct(v))
            assertFalse(e.charging)
        }
    }

    @Test fun ridingResets() {
        val c = ChargeEstimator()
        c.update(0, 0.0, 76.0, -2.0, 70)
        assertFalse(c.update(11_000, 12.0, 76.0, -2.0, 70).charging)
    }

    @Test fun durationText() {
        assertEquals("42 min", ChargeEstimator.duration(42))
        assertEquals("1 h 05 min", ChargeEstimator.duration(65))
    }

    @Test fun oneSecondDipWhileParkingIsNotCharging() {
        // Exact readings from the end of the Dec 5, 2026 V9 ride.
        val c = ChargeEstimator()
        val seq = listOf(0.43 to 81.03, 0.39 to 81.06, 0.15 to 81.04, 0.0 to 81.06, 0.87 to 80.48,
            0.0 to 81.07, 0.0 to 81.09, 0.0 to 81.08, 0.0 to 81.08, 0.0 to 81.09)
        seq.forEachIndexed { i, (spd, v) -> assertFalse(c.update(i * 1000L, spd, v, 0.05, 84).charging) }
    }
}
