package org.noobie.app.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickPacketTest {
    @Test fun roundTrip() {
        val i = StickPacket.Info(
            metric = false, wheelLive = true, recording = true, gpsLost = false,
            speed = 21.4, batteryPercent = 64, loadPercent = 48, alarmPercent = 75,
            safeSpeed = 23.3, temperature = 91.0, tripDistance = 8.28, speedAlert = 27.0, sos = 7, guard = 2,
        )
        val b = StickPacket.encode(i)
        assertEquals(16, b.size)
        val back = StickPacket.decode(b)!!
        assertEquals(21.4, back.speed, 0.001)
        assertEquals(64, back.batteryPercent)
        assertEquals(48, back.loadPercent)
        assertEquals(75, back.alarmPercent)
        assertEquals(23.3, back.safeSpeed!!, 0.001)
        assertEquals(91.0, back.temperature!!, 0.001)
        assertEquals(8.3, back.tripDistance, 0.001)
        assertEquals(27.0, back.speedAlert, 0.001)
        assertEquals(7, back.sos)
        assertEquals(2, back.guard)
        assertTrue(back.wheelLive && back.recording && !back.metric && !back.gpsLost)
    }

    @Test fun unknownsAndNegativeTemperature() {
        val b = StickPacket.encode(StickPacket.Info(metric = true, wheelLive = false, temperature = -7.0))
        val back = StickPacket.decode(b)!!
        assertNull(back.batteryPercent)
        assertNull(back.loadPercent)
        assertNull(back.safeSpeed)
        assertEquals(-7.0, back.temperature!!, 0.001)
        assertNull(StickPacket.decode(StickPacket.encode(StickPacket.Info(metric = true, wheelLive = false)))!!.temperature)
    }

    @Test fun exactBytesTheFirmwareExpects() {
        val b = StickPacket.encode(StickPacket.Info(metric = false, wheelLive = true, speed = 25.6, batteryPercent = 80,
            loadPercent = 61, alarmPercent = 80, safeSpeed = 26.4, temperature = 66.0, tripDistance = 1.5, speedAlert = 27.0))
        val hex = b.joinToString("") { "%02x".format(it) }
        // 01 · flags 02 · 256=0x0100 · 80 · 61 · 80 · 264=0x0108 · 66 · 15 · 27 · 0 0
        assertEquals("01020001503d50080142000f001b0000", hex)
    }

    @Test fun loadBandsFollowTheAlarm() {
        assertEquals(StickPacket.Band.GREEN, StickPacket.band(59, 80))
        assertEquals(StickPacket.Band.YELLOW, StickPacket.band(60, 80))
        assertEquals(StickPacket.Band.YELLOW, StickPacket.band(79, 80))
        assertEquals(StickPacket.Band.RED, StickPacket.band(80, 80))
        assertEquals(StickPacket.Band.YELLOW, StickPacket.band(55, 75))   // V9
        assertEquals(StickPacket.Band.UNKNOWN, StickPacket.band(null, 80))
    }
}
