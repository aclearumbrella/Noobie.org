package org.noobie.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeHistoryTest {
    private val h = 3_600_000L
    private val s18 = "KSN-S18Pro+--5909"

    /** A charge from [from] % at [rate] points an hour, started [day] days in. */
    private fun charge(day: Int, from: Int, to: Int, rate: Double, peak: Double = 84.0, topped: Boolean = true): ChargeSession {
        val start = 1_796_000_000_000L + day * 24 * h
        val to80 = start + ((80 - from) / rate * h).toLong()
        val end = start + ((to - from) / rate * h).toLong() + h
        return ChargeSession(start, end, s18, from, to, 72.0, peak, to80, topped)
    }

    @Test fun fileRoundTrip() {
        val c = listOf(charge(0, 45, 100, 17.0), charge(1, 60, 85, 18.0, topped = false))
        assertEquals(c, ChargeFile.parse(listOf(ChargeFile.HEADER) + c.map { ChargeFile.row(it) }))
    }

    @Test fun rateUsesTheStretchTo80() {
        assertEquals(17.0, charge(0, 45, 100, 17.0).rateTo80!!, 0.1)
        assertNull(charge(0, 75, 100, 17.0).rateTo80) // started too high to measure
    }

    @Test fun normalChargesAreNotFlagged() {
        val past = listOf(charge(0, 45, 100, 17.0), charge(2, 50, 100, 16.0), charge(4, 40, 100, 18.0))
        assertTrue(ChargeHistory.flags(charge(6, 45, 100, 16.5), past).isEmpty())
        // Not enough history yet: nothing to compare with.
        assertTrue(ChargeHistory.flags(charge(6, 45, 100, 8.0), past.take(1)).isEmpty())
    }

    @Test fun slowAndLowChargesAreFlagged() {
        val past = listOf(charge(0, 45, 100, 17.0), charge(2, 50, 100, 16.0), charge(4, 40, 100, 18.0))
        val f = ChargeHistory.flags(charge(6, 45, 100, 11.0, peak = 83.4), past)
        assertEquals(2, f.size)
        assertEquals("Charged slower than usual (11 % an hour; usually 17).", f[0])
        assertEquals("Finished at a lower voltage than usual (83.4 V; usually 84.0 V).", f[1])
    }

    @Test fun otherWheelsDontCount() {
        val past = listOf(charge(0, 45, 100, 17.0), charge(2, 50, 100, 16.0)).map { it.copy(wheel = "V9-E00055CC") }
        assertTrue(ChargeHistory.flags(charge(6, 45, 100, 8.0), past).isEmpty())
    }
}
