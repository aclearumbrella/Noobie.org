package org.noobie.app.wheel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Run in Android Studio: right-click this file > Run 'LoadModelTest'. */
class LoadModelTest {

    /** Makes riding data from a known wheel (k, r, sag) so we can check the model learns it. */
    private fun ride(model: LoadModel, k: Double, r: Double, sag: Double, seconds: Int) {
        for (t in 0 until seconds) {
            val speed = 12.0 + 20.0 * ((t % 60) / 60.0)          // 12-32 km/h, repeating
            val current = 2.0 + 18.0 * (((t * 7) % 23) / 23.0)  // 2-20 A, mixed
            val voltage = 74.0 - sag * current
            val load = (100.0 * (k * speed + r * current) / voltage).roundToInt()
            model.update(speed, current, voltage, load)
        }
    }

    @Test
    fun notReadyUntilEnoughRiding() {
        val m = LoadModel()
        assertFalse(m.ready)
        assertEquals(null, m.safeSpeedKmh(74.0, 80))
        ride(m, 1.3, 0.28, 0.14, 30)
        assertFalse(m.ready)
        ride(m, 1.3, 0.28, 0.14, 300)
        assertTrue(m.ready)
    }

    @Test
    fun learnsTheWheel() {
        val m = LoadModel()
        ride(m, 1.3, 0.28, 0.14, 600)
        assertEquals(1.3, m.k, 0.03)
        assertEquals(0.28, m.r, 0.05)
        assertEquals(0.14, m.sag, 0.02)
    }

    @Test
    fun s18PriorMatchesRideOneTable() {
        val m = LoadModel.kingSongS18Prior()
        assertTrue(m.ready)
        // Today's battery (73.8 V at rest), 80 % alarm: about 25.6 mph
        assertEquals(25.6, m.safeSpeedKmh(73.8, 80)!! * 0.621371, 0.2)
        // Full battery (84 V): about 29.5 mph
        assertEquals(29.5, m.safeSpeedKmh(84.0, 80)!! * 0.621371, 0.2)
        // Lower alarm = lower safe speed
        assertTrue(m.safeSpeedKmh(73.8, 70)!! < m.safeSpeedKmh(73.8, 80)!!)
        // Predicted load at 23.6 mph pushing 22 A on today's battery is about 79 % (what the wheel reported)
        assertEquals(79.0, m.predictLoad(23.6 / 0.621371, 22.33, 74.0)!!, 2.0)
    }

    @Test
    fun savedModelNotReplacedByAFewSamples() {
        val m = LoadModel.kingSongS18Prior()
        ride(m, 3.0, 1.0, 0.3, 20)  // a few odd samples
        assertEquals(1.292, m.k, 0.0001)
    }

    @Test
    fun ignoresSlowAndNoLoad() {
        val m = LoadModel()
        repeat(200) { m.update(3.0, 1.0, 74.0, 10) }   // too slow
        repeat(200) { m.update(20.0, 5.0, 74.0, 0) }   // no load reading
        assertFalse(m.ready)
    }
}
