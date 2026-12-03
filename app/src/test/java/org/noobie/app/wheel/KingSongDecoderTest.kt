package org.noobie.app.wheel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.noobie.app.wheel.KingSongDecoder.Companion.hex

/**
 * Real packets from Sean's KingSong S18 Pro+ (Dec 1, 2026 raw log).
 * Run in Android Studio: right-click this file > Run 'KingSongDecoderTest'.
 */
class KingSongDecoderTest {

    private val tol = 0.001

    @Test
    fun liveDataAtRest() {
        val d = KingSongDecoder("KSN-S18Pro+--5909", clock = { 1_000L })
        assertTrue(d.decode(hex("AA55F91F0000010084351900080701E0A9145A5A")))
        assertEquals(81.85, d.data.voltage, tol)
        assertEquals(0.0, d.data.speedKmh, tol)
        assertEquals(79.236, d.data.totalKm, tol)      // 49.23 mi, matches EUC World
        assertEquals(0.25, d.data.currentA, tol)
        assertEquals(18.0, d.data.temperatureC, tol)
        assertEquals(84, d.data.voltageClass)
        assertFalse(d.data.batteryGuessed)
        assertEquals(96, d.data.batteryPercent)
    }

    @Test
    fun liveDataTireSpinning() {
        val d = KingSongDecoder("KSN-S18Pro+--5909", clock = { 1_000L })
        d.decode(hex("AA55E91FA201010084355F00080701E0A9145A5A"))
        assertEquals(4.18, d.data.speedKmh, tol)
        assertEquals(0.95, d.data.currentA, tol)
        assertEquals(81.69, d.data.voltage, tol)
    }

    @Test
    fun negativeCurrent() {
        val d = KingSongDecoder("KSN-S18Pro+--5909")
        d.decode(hex("AA55F51F980101008435F7FF080701E0A9145A5A"))
        assertEquals(-0.09, d.data.currentA, tol)
    }

    @Test
    fun distanceTimeTopSpeed() {
        val d = KingSongDecoder("KSN-S18Pro+--5909")
        assertTrue(d.decode(hex("AA55000000002000ED01140100000807B9145A5A")))
        assertEquals(0.0, d.data.tripKm, tol)
        assertEquals(32, d.data.wheelSeconds)
        assertEquals(4.93, d.data.topSpeedKmh, tol)
        assertFalse(d.data.fanOn)
        assertFalse(d.data.charging)
        assertEquals(18.0, d.data.temperature2C!!, tol)
    }

    @Test
    fun speedLimitAndLoad() {
        val d = KingSongDecoder("KSN-S18Pro+--5909")
        assertTrue(d.decode(hex("AA55D00700000000000000000F000000F6145A5A")))
        assertEquals(20.0, d.data.wheelSpeedLimitKmh, tol)   // 12.4 mph, matches EUC World
        d.decode(hex("AA55100E00000000000000000F000000F6145A5A"))
        assertEquals(36.0, d.data.wheelSpeedLimitKmh, tol)
        assertTrue(d.decode(hex("AA550000000000000000000000003306F5145A5A")))
        assertEquals(6, d.data.loadPercent)
    }

    @Test
    fun nameAndFirmware() {
        // Example name packet from WheelLog's tests ("KS-S18-0205").
        val d = KingSongDecoder()
        assertTrue(d.decode(hex("aa554b532d5331382d30323035000000bb1484fd")))
        assertEquals("KS-S18", d.data.model)
        assertEquals("2.05", d.data.firmware)
    }

    @Test
    fun ignoresOtherPackets() {
        val d = KingSongDecoder()
        assertFalse(d.decode(hex("0011223344")))                                   // too short
        assertFalse(d.decode(hex("BB55F91F0000010084351900080701E0A9145A5A")))     // wrong header
        assertFalse(d.decode(hex("AA550000000000000000000000000000E1145A5A")))     // type not decoded yet
    }

    @Test
    fun movingAverage() {
        var now = 0L
        val d = KingSongDecoder("KSN-S18Pro+--5909", clock = { now })
        // 10 km/h for 10 packets, 0.4 s apart
        repeat(11) {
            d.decode(hex("AA55F91FE803010084351900080701E0A9145A5A")) // E803 = 1000 = 10.00 km/h
            now += 400
        }
        assertEquals(10.0, d.data.avgSpeedKmh, 0.01)
    }

    @Test
    fun batteryRanges84V() {
        assertEquals(100, KingSongDecoder.batteryPercent(84.0, 84))
        assertEquals(0, KingSongDecoder.batteryPercent(60.0, 84))
        assertEquals(50, KingSongDecoder.batteryPercent(72.5, 84))
    }

    @Test
    fun batteryStaysSteadyUnderLoad() {
        // Real packets rebuilt from Sean's Dec 1 ride: 75.14 V at rest (0 A),
        // then 70.04 V while pulling 22.33 A at 23.6 mph.
        val d = KingSongDecoder("KSN-S18Pro+--5909")
        d.decode(live(voltage = 75.14, current = 0.0))
        assertEquals(63, d.data.batteryPercent)
        d.decode(live(voltage = 70.04, current = 22.33))
        assertEquals(63, d.data.batteryPercent)            // steady: not fooled by the sag
        assertEquals(37, d.data.batteryUnderLoadPercent)   // the sagging value is still available
        d.decode(live(voltage = 73.84, current = 0.0))      // stopped at the end of the ride
        assertEquals(56, d.data.batteryPercent)
    }

    @Test
    fun batteryOnlyCountsDownWhileRiding() {
        // From Sean's Dec 2 ride: braking (regen) and coasting made the old battery % bounce 3–4 points.
        var now = 0L
        val d = KingSongDecoder("KSN-S18Pro+--5909", clock = { now })
        d.decode(live(voltage = 80.40, current = 0.0, speedKmh = 30.0))  // 89 %
        assertEquals(89, d.data.batteryPercent)
        now += 1000
        d.decode(live(voltage = 81.20, current = -2.1, speedKmh = 30.0)) // braking: voltage jumps up
        assertEquals(89, d.data.batteryPercent)                          // not trusted, no jump up
        repeat(60) {                                                     // a minute of coasting a bit higher
            now += 1000
            d.decode(live(voltage = 80.80, current = 1.0, speedKmh = 30.0))
        }
        assertEquals(89, d.data.batteryPercent)                          // riding: never goes up
        now += 1000
        d.decode(live(voltage = 80.80, current = 0.0, speedKmh = 0.0))   // stopped: shows the real value
        assertEquals(91, d.data.batteryPercent)
    }

    @Test
    fun batteryFollowsTrustedReadingsWithinAboutAMinute() {
        // Dec 3, 2026: only 1 reading in 6 is trusted while riding. The shown % must still follow
        // within about a minute of riding, not run 5-10 points high and drop all at once at a stop.
        var now = 0L
        val d = KingSongDecoder("KSN-S18Pro+--5909", clock = { now })
        d.decode(live(voltage = 79.70, current = 0.0, speedKmh = 0.0))   // parked: 86 %
        assertEquals(86, d.data.batteryPercent)
        repeat(20) {                                                     // 2 minutes of riding
            repeat(5) { now += 1000; d.decode(live(voltage = 76.00, current = 12.0, speedKmh = 30.0)) }
            now += 1000; d.decode(live(voltage = 77.60, current = 1.0, speedKmh = 30.0)) // trusted: 76 %
        }
        assertTrue(d.data.batteryPercent <= 78)
    }

    /** Builds a KingSong A9 live packet. */
    private fun live(voltage: Double, current: Double, speedKmh: Double = 0.0): ByteArray {
        val p = ByteArray(20)
        p[0] = 0xAA.toByte(); p[1] = 0x55
        val v = Math.round(voltage * 100).toInt()
        p[2] = (v and 0xFF).toByte(); p[3] = (v shr 8).toByte()
        // total distance 98.952 km = 98952 m: high word first, each word low byte first
        p[6] = 0x01; p[7] = 0x00; p[8] = (98952 and 0xFF).toByte(); p[9] = ((98952 shr 8) and 0xFF).toByte()
        val sp = Math.round(speedKmh * 100).toInt()
        p[4] = (sp and 0xFF).toByte(); p[5] = (sp shr 8).toByte()
        val c = Math.round(current * 100).toInt()
        p[10] = (c and 0xFF).toByte(); p[11] = (c shr 8).toByte()
        p[12] = 0x58; p[13] = 0x02 // 6.00 °C
        p[16] = 0xA9.toByte(); p[17] = 0x14; p[18] = 0x5A; p[19] = 0x5A
        return p
    }
}
