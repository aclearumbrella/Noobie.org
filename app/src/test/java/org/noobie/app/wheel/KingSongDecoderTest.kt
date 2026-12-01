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
}
