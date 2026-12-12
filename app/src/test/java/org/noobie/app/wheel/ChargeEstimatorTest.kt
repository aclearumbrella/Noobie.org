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
        assertFalse(e.charging)            // a jump alone isn't enough (kickstand does that too)
        // 3 A charger on ~13 Ah: about 22 % an hour = 4.4 V an hour on 20 cells.
        repeat(6 * 60) { t += 1000; v += 4.4 / 3600; e = c.update(t, 0.0, v, null, pct(v)) }
        assertTrue(e.charging)             // still climbing after 5 minutes: charging
        repeat(14 * 60) { t += 1000; v += 4.4 / 3600; e = c.update(t, 0.0, v, null, pct(v)) }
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

    @Test fun kickstandJumpIsNotCharging() {
        // V9 on its kickstand (Dec 6, 2026): balancing stops, voltage jumps ~0.5 V,
        // then creeps up a little more and levels off. Must never show CHARGING.
        val c = ChargeEstimator()
        val slow = ChargeEstimator()     // same, but settling twice as slowly
        var t = 0L
        repeat(30) { assertFalse(c.update(t, 0.0, 80.5, 1.5, 83).charging); slow.update(t, 0.0, 80.5, 1.5, 83); t += 1000 }
        for (s in 0..900) {
            val v = 81.0 + 0.25 * (1 - Math.exp(-s / 60.0))
            assertFalse(slow.update(t, 0.0, 81.0 + 0.25 * (1 - Math.exp(-s / 120.0)), 0.02, 83).charging)
            assertFalse(c.update(t, 0.0, v, 0.02, 83).charging)
            t += 1000
        }
    }

    @Test fun slowOneAmpChargerStillCounts() {
        // 1 A into the V9's ~6 Ah pack: about 16 % an hour = 3.2 V an hour.
        val c = ChargeEstimator()
        var t = 0L
        var v = 80.0
        repeat(30) { c.update(t, 0.0, v, null, 75); t += 1000 }
        v += 0.3
        var e = c.update(t, 0.0, v, null, 75)
        repeat(6 * 60) { t += 1000; v += 3.2 / 3600; e = c.update(t, 0.0, v, null, 75) }
        assertTrue(e.charging)
    }

    // Dec 8, 2026 S18 charge: whole-number % made "time to 90 %" jump around. The predicted finish
    // time should now hold steady while the charge goes at a steady speed.
    @Test fun timeToNinetyHoldsSteady() {
        val c = ChargeEstimator()
        var t = 0L
        var v = 71.2
        repeat(30) { c.update(t, 0.0, v, 0.25, pct(v)); t += 1000 }   // parked
        v += 0.4                                                       // charger in
        val finishes = ArrayList<Double>()
        repeat(90 * 60) { i ->
            t += 1000; v += 3.0 / 3600
            val e = c.update(t, 0.0, v, 0.25, pct(v))
            if (i >= 40 * 60 && i % 60 == 0) finishes.add(t / 60_000.0 + e.minutesTo90!!)
        }
        // 3 V an hour = 15 points an hour; 90 % is 80.5 V: 8.9 V to go = 178 min after plugging in (30 s parked first).
        finishes.forEach { assertEquals(179.0, it, 3.0) }
        for (k in 1 until finishes.size) assertTrue(kotlin.math.abs(finishes[k] - finishes[k - 1]) <= 1.5)
    }

    // Dec 12, 2026: Noobie said 100 % while the charger light was still red. On KingSong, 100 % is
    // 82.5 V but the charger goes on to 84 V: show "topping up" until the voltage levels off.
    @Test fun toppingUpUntilTheVoltageLevelsOff() {
        val c = ChargeEstimator()
        var t = 0L
        var v = 79.6
        var e = c.update(t, 0.0, v, 0.25, pct(v))
        repeat(30) { t += 1000; e = c.update(t, 0.0, v, 0.25, pct(v)) } // parked
        v += 0.4                                                           // charger in
        // Charge at 3 V an hour up to 84.0 V, then hold there (the charger finishing).
        repeat(150 * 60) {
            t += 1000
            v = minOf(84.0, v + 3.0 / 3600)
            e = c.update(t, 0.0, v, 0.25, pct(v))
            if (v >= 82.6 && v < 83.9) {
                assertTrue(e.charging)
                assertTrue(e.toppingUp)
                assertFalse(e.full)
            }
        }
        // Reached 84.0 V at 80 minutes; flat for 15 minutes after that = full.
        assertTrue(e.full)
        assertFalse(e.toppingUp)
        assertEquals(84.0, e.peakVoltage, 0.001)
    }
}
