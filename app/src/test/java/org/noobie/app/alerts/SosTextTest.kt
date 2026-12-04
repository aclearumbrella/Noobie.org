package org.noobie.app.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SosTextTest {
    private val chicago = TimeZone.getTimeZone("America/Chicago")
    private val at1142 = 1_796_406_120_000L   // Dec 4, 2026, 11:42 AM in Chicago

    @Test fun messageWithLocationAndWheel() {
        val m = SosText.message(
            SosText.Where(42.480881, -88.079469, 3.8, 12), "KSN-S18Pro+--5909", "0 mph", 56, at1142, chicago,
        )
        assertTrue(m.startsWith("NOOBIE SOS: I may need help."))
        assertTrue(m.contains("https://maps.google.com/?q=42.48088,-88.07947"))
        assertTrue(m.contains("(within 4 m, 12 s ago, 11:42 AM)"))
        assertTrue(m.contains("Wheel: KSN-S18Pro+--5909, 0 mph, battery 56%."))
        assertTrue(m.endsWith("I'll be calling you now."))
    }

    @Test fun messageWithoutLocation() {
        val m = SosText.message(null, null, null, null, at1142, chicago)
        assertTrue(m.contains("Location unknown (no GPS fix), sent at 11:42 AM."))
        assertFalse(m.contains("Wheel:"))
    }

    @Test fun oldFixSaysMinutes() {
        val m = SosText.message(SosText.Where(42.0, -88.0, null, 185), null, null, null, at1142, chicago)
        assertTrue(m.contains("(3 min ago, 11:42 AM)"))
    }

    @Test fun phoneNumbers() {
        assertEquals("8475550100", SosText.cleanNumber("(847) 555-0100"))
        assertEquals("+18475550100", SosText.cleanNumber(" +1 847-555-0100 "))
        assertTrue(SosText.looksLikeNumber("847-555-0100"))
        assertFalse(SosText.looksLikeNumber("911"))
        assertFalse(SosText.looksLikeNumber(""))
    }
}
