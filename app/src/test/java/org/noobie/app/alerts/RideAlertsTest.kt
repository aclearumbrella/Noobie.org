package org.noobie.app.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.noobie.app.wheel.WheelData

/** Run in Android Studio: right-click this file > Run 'RideAlertsTest'. */
class RideAlertsTest {

    private val s = AlertSettings(voiceOn = true, speedAlertMph = 15, reportEveryMiles = 1.0)
    private fun wheel(
        mph: Double = 0.0,
        battery: Int = 95,
        totalKm: Double = 100.0,
        load: Int = 10,
        tempF: Double = 60.0,
    ) = WheelData(
        speedKmh = mph / RideAlerts.MILES_PER_KM,
        batteryPercent = battery,
        totalKm = totalKm,
        loadPercent = load,
        temperatureC = (tempF - 32.0) * 5.0 / 9.0,
        isReal = true,
    )

    private fun texts(list: List<RideAlerts.Message>) = list.map { it.text }

    @Test
    fun connectLostReconnect() {
        val a = RideAlerts()
        assertEquals(listOf("Wheel connected. Battery 95 percent"), texts(a.evaluate(0, wheel(), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(500, wheel(), true, 80, s)))
        val lost = a.evaluate(1000, wheel(), false, 80, s)
        assertEquals(listOf("Warning. Wheel connection lost"), texts(lost))
        assertTrue(lost[0].urgent)
        assertEquals(listOf("Wheel reconnected"), texts(a.evaluate(1500, wheel(), true, 80, s)))
    }

    @Test
    fun speedAlertRepeatsEveryThreeSeconds() {
        val a = RideAlerts()
        a.evaluate(0, wheel(mph = 10.0), true, 80, s)
        assertEquals(listOf("Speed 16"), texts(a.evaluate(500, wheel(mph = 16.2), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(2000, wheel(mph = 16.4), true, 80, s)))
        assertEquals(listOf("Speed 17"), texts(a.evaluate(3500, wheel(mph = 16.8), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(7000, wheel(mph = 14.0), true, 80, s)))
    }

    @Test
    fun batteryDipFromAccelerationIsIgnored() {
        val a = RideAlerts()
        a.evaluate(0, wheel(battery = 91), true, 80, s)
        // dips to 88 for 3 s while accelerating, then recovers
        assertEquals(emptyList<String>(), texts(a.evaluate(1000, wheel(battery = 88), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(4000, wheel(battery = 88), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(4500, wheel(battery = 91), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(20000, wheel(battery = 91), true, 80, s)))
    }

    @Test
    fun batteryRealDropIsAnnouncedAfterTenSeconds() {
        val a = RideAlerts()
        a.evaluate(0, wheel(battery = 91), true, 80, s)
        assertEquals(emptyList<String>(), texts(a.evaluate(1000, wheel(battery = 89), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(10000, wheel(battery = 89), true, 80, s)))
        assertEquals(listOf("Battery 89 percent"), texts(a.evaluate(11000, wheel(battery = 89), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(30000, wheel(battery = 88), true, 80, s)))
    }

    @Test
    fun batteryLowIsUrgent() {
        val a = RideAlerts()
        a.evaluate(0, wheel(battery = 31), true, 80, s)
        a.evaluate(1000, wheel(battery = 29), true, 80, s)
        a.evaluate(12000, wheel(battery = 29), true, 80, s)          // "Battery 29 percent"
        a.evaluate(13000, wheel(battery = 19), true, 80, s)
        val low = a.evaluate(24000, wheel(battery = 19), true, 80, s)
        assertEquals(listOf("Battery low. 19 percent"), texts(low))
        assertTrue(low[0].urgent)
    }

    @Test
    fun reportEveryMile() {
        val a = RideAlerts()
        a.evaluate(0, wheel(totalKm = 100.0), true, 80, s)
        assertEquals(emptyList<String>(), texts(a.evaluate(1000, wheel(mph = 12.0, totalKm = 101.0), true, 80, s)))
        assertEquals(
            listOf("1.0 miles. Speed 12. Battery 95 percent. Phone 80 percent."),
            texts(a.evaluate(2000, wheel(mph = 12.0, totalKm = 101.61), true, 80, s)),
        )
        assertEquals(emptyList<String>(), texts(a.evaluate(3000, wheel(mph = 12.0, totalKm = 102.0), true, 80, s)))
        assertEquals(
            listOf("2.0 miles. Speed 11. Battery 95 percent. Phone 80 percent."),
            texts(a.evaluate(4000, wheel(mph = 11.0, totalKm = 103.22), true, 80, s)),
        )
    }

    @Test
    fun phoneBatteryLowOnce() {
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 30, s)
        assertEquals(listOf("Phone battery low. 15 percent"), texts(a.evaluate(500, wheel(), true, 15, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(1000, wheel(), true, 14, s)))
    }

    @Test
    fun voiceOffSaysNothing() {
        val a = RideAlerts()
        val quiet = s.copy(voiceOn = false)
        assertEquals(emptyList<String>(), texts(a.evaluate(0, wheel(mph = 20.0), true, 10, quiet)))
    }

    @Test
    fun powerAlarmRepeatsEveryTwoSecondsAndIsUrgent() {
        val a = RideAlerts()
        a.evaluate(0, wheel(load = 40), true, 80, s)
        val first = a.evaluate(500, wheel(load = 82), true, 80, s)
        assertEquals(listOf("Power 82"), texts(first))
        assertTrue(first[0].urgent)
        assertEquals(emptyList<String>(), texts(a.evaluate(1500, wheel(load = 85), true, 80, s)))
        assertEquals(listOf("Power 88"), texts(a.evaluate(2500, wheel(load = 88), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(5000, wheel(load = 60), true, 80, s)))
    }

    @Test
    fun powerAlarmBeatsSpeedAlert() {
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 80, s)
        // fast AND high load: only the power alarm is spoken
        assertEquals(listOf("Power 90"), texts(a.evaluate(500, wheel(mph = 18.0, load = 90), true, 80, s)))
    }

    @Test
    fun powerAlarmOff() {
        val a = RideAlerts()
        val off = s.copy(powerAlarmPercent = 0)
        a.evaluate(0, wheel(), true, 80, off)
        assertEquals(emptyList<String>(), texts(a.evaluate(500, wheel(load = 99), true, 80, off)))
    }

    @Test
    fun temperatureAlarmEveryMinute() {
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 80, s)
        assertEquals(listOf("Temperature high. 141 degrees"), texts(a.evaluate(500, wheel(tempF = 141.0), true, 80, s)))
        assertEquals(emptyList<String>(), texts(a.evaluate(30_000, wheel(tempF = 142.0), true, 80, s)))
        assertEquals(listOf("Temperature high. 143 degrees"), texts(a.evaluate(61_000, wheel(tempF = 143.0), true, 80, s)))
    }
}
