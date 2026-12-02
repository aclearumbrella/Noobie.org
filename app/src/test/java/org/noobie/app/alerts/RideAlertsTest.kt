package org.noobie.app.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.noobie.app.wheel.WheelData

/** Run in Android Studio: right-click this file > Run 'RideAlertsTest'. */
class RideAlertsTest {

    // Time reports and preflight limit off here; they have their own tests below.
    private val s = AlertSettings(
        voiceOn = true, speedAlertKmh = mphToKmh(15), reportEveryDistance = 1.0, reportEverySec = 0, preflightLimit = false,
        onlyWhenMoving = false, // has its own tests below
    )
    private fun mphToKmh(mph: Int) = mph / RideAlerts.MILES_PER_KM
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

    @Test
    fun timeReportEveryMinuteWhileMoving() {
        val a = RideAlerts()
        val t = s.copy(reportEverySec = 60)
        a.evaluate(0, wheel(mph = 12.0, battery = 95), true, 80, t)                 // "Wheel connected…"
        assertEquals(emptyList<String>(), texts(a.evaluate(30_000, wheel(mph = 12.0, battery = 95), true, 80, t)))
        assertEquals(listOf("Speed 13. Battery 94"), texts(a.evaluate(60_500, wheel(mph = 12.6, battery = 94), true, 80, t)))
        assertEquals(emptyList<String>(), texts(a.evaluate(90_000, wheel(mph = 12.0, battery = 94), true, 80, t)))
        assertEquals(listOf("Speed 11. Battery 94"), texts(a.evaluate(121_000, wheel(mph = 11.0, battery = 94), true, 80, t)))
    }

    @Test
    fun timeReportQuietWhenStopped() {
        val a = RideAlerts()
        val t = s.copy(reportEverySec = 30)
        a.evaluate(0, wheel(mph = 0.0), true, 80, t)
        assertEquals(emptyList<String>(), texts(a.evaluate(45_000, wheel(mph = 0.5), true, 80, t)))
        // Starts moving again: report right away, since it's overdue
        assertEquals(listOf("Speed 8. Battery 95"), texts(a.evaluate(46_000, wheel(mph = 8.0), true, 80, t)))
    }

    @Test
    fun timeReportGivesWayToAlarms() {
        val a = RideAlerts()
        val t = s.copy(reportEverySec = 30)
        a.evaluate(0, wheel(mph = 10.0), true, 80, t)
        // Due at 30 s, but the speed alert is speaking: skip the report this time
        assertEquals(listOf("Speed 16"), texts(a.evaluate(31_000, wheel(mph = 16.0), true, 80, t)))
        assertEquals(listOf("Speed 12. Battery 95"), texts(a.evaluate(31_500, wheel(mph = 12.0), true, 80, t)))
    }

    /** A wheel with the S18 model learned, at today's battery (73.8 V at rest): safe speed about 25.6 mph at 80 %. */
    private fun learnedWheel(mph: Double, load: Int = 40) = wheel(mph = mph, load = load).copy(
        modelReady = true, loadK = 1.292, loadR = 0.278, sagVPerA = 0.144, modelSamples = 50, restVoltage = 73.8,
    )

    @Test
    fun safeSpeedWarningBeatsSpeedAlert() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 10.0), true, 80, s)
        // 26 mph: over the 15 mph speed alert AND over the safe speed: only the safe speed is said
        val w = a.evaluate(500, learnedWheel(mph = 26.0), true, 80, s)
        assertEquals(listOf("Safe speed 26"), texts(w))
        assertTrue(w[0].urgent)
        assertEquals(emptyList<String>(), texts(a.evaluate(3000, learnedWheel(mph = 26.0), true, 80, s)))
        assertEquals(listOf("Safe speed 26"), texts(a.evaluate(5600, learnedWheel(mph = 26.0), true, 80, s)))
    }

    @Test
    fun powerAlarmBeatsSafeSpeed() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 10.0), true, 80, s)
        assertEquals(listOf("Power 85"), texts(a.evaluate(500, learnedWheel(mph = 27.0, load = 85), true, 80, s)))
    }

    @Test
    fun lowerPowerAlarmLowersSafeSpeed() {
        val a = RideAlerts()
        val s70 = s.copy(powerAlarmPercent = 70)
        a.evaluate(0, learnedWheel(mph = 10.0), true, 80, s70)
        // 23 mph is under the 80 % safe speed (25.6) but over the 70 % one (about 22)
        assertEquals(listOf("Safe speed 22"), texts(a.evaluate(500, learnedWheel(mph = 23.0), true, 80, s70)))
    }

    @Test
    fun timeReportIncludesSafeSpeed() {
        val a = RideAlerts()
        val t = s.copy(reportEverySec = 60, speedAlertKmh = mphToKmh(30))
        a.evaluate(0, learnedWheel(mph = 18.0), true, 80, t)
        assertEquals(
            listOf("Speed 18. Safe 26. Battery 95"),
            texts(a.evaluate(61_000, learnedWheel(mph = 18.0), true, 80, t)),
        )
    }

    @Test
    fun safeSpeedVoiceOff() {
        val a = RideAlerts()
        val off = s.copy(safeSpeedVoice = false, reportEverySec = 60, speedAlertKmh = mphToKmh(40))
        a.evaluate(0, learnedWheel(mph = 18.0), true, 80, off)
        assertEquals(emptyList<String>(), texts(a.evaluate(500, learnedWheel(mph = 27.0), true, 80, off)))
        assertEquals(listOf("Speed 18. Battery 95"), texts(a.evaluate(61_000, learnedWheel(mph = 18.0), true, 80, off)))
    }

    // ---------------- Preflight limit ----------------
    // learnedWheel at 73.8 V rest, 80 % alarm, hard push 20 A: limit = 24 mph (24.6 rounded down)

    private val p = s.copy(preflightLimit = true)

    @Test
    fun preflightAnnouncesSuggestedTiltback() {
        val a = RideAlerts()
        val first = texts(a.evaluate(0, learnedWheel(mph = 0.0).copy(batteryPercent = 59), true, 80, p))
        assertTrue(first.contains("Preflight. Battery 59 percent. Suggested tiltback 24 miles per hour."))
        assertEquals(24.0, a.tripLimit!!, 0.001)
    }

    @Test
    fun overLimitWarnsLongThenShort() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p)
        assertEquals(listOf("Safe limit 24. Going faster risks a cutout."),
            texts(a.evaluate(500, learnedWheel(mph = 24.2), true, 80, p)))
        assertEquals(emptyList<String>(), texts(a.evaluate(3000, learnedWheel(mph = 24.5), true, 80, p)))
        assertEquals(listOf("Limit 24"), texts(a.evaluate(5600, learnedWheel(mph = 24.5), true, 80, p)))
        // back under, then over again: the full sentence again
        a.evaluate(6000, learnedWheel(mph = 20.0), true, 80, p)
        assertEquals(listOf("Safe limit 24. Going faster risks a cutout."),
            texts(a.evaluate(12000, learnedWheel(mph = 24.1), true, 80, p)))
    }

    @Test
    fun limitStaysFixedWhileMovingEvenIfBatteryRecovers() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p)
        // moving; resting voltage reads higher (would allow 26): the limit must NOT go up while riding
        a.evaluate(1000, learnedWheel(mph = 15.0).copy(restVoltage = 76.0), true, 80, p)
        assertEquals(24.0, a.tripLimit!!, 0.001)
    }

    @Test
    fun limitDropsWhileMovingWhenBatteryDrains() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p)
        val lowered = texts(a.evaluate(1000, learnedWheel(mph = 14.0).copy(restVoltage = 71.0), true, 80, p))
        assertEquals(listOf("Limit lowered to 23."), lowered)
        assertEquals(23.0, a.tripLimit!!, 0.001)
    }

    @Test
    fun limitRefreshesAfterTenSecondStop() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p)
        a.evaluate(1000, learnedWheel(mph = 15.0), true, 80, p)
        // stopped, battery reads higher at rest now (limit 25): nothing until 10 s
        assertEquals(emptyList<String>(), texts(a.evaluate(2000, learnedWheel(mph = 0.0).copy(restVoltage = 75.3), true, 80, p)))
        assertEquals(emptyList<String>(), texts(a.evaluate(11000, learnedWheel(mph = 0.0).copy(restVoltage = 75.3), true, 80, p)))
        assertEquals(listOf("Limit updated. Suggested tiltback 25."),
            texts(a.evaluate(12500, learnedWheel(mph = 0.0).copy(restVoltage = 75.3), true, 80, p)))
        // only once per stop
        assertEquals(emptyList<String>(), texts(a.evaluate(30000, learnedWheel(mph = 0.0).copy(restVoltage = 76.0), true, 80, p)))
    }

    @Test
    fun timeReportSaysLimit() {
        val a = RideAlerts()
        val t = p.copy(reportEverySec = 60, speedAlertKmh = mphToKmh(30))
        a.evaluate(0, learnedWheel(mph = 18.0), true, 80, t)
        assertEquals(listOf("Speed 18. Limit 24. Battery 95"),
            texts(a.evaluate(61_000, learnedWheel(mph = 18.0), true, 80, t)))
    }

    @Test
    fun resetPreflightAnnouncesAgain() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p)
        a.resetPreflight()
        assertTrue(texts(a.evaluate(500, learnedWheel(mph = 0.0), true, 80, p)).any { it.startsWith("Preflight.") })
    }

    // ---------------- Metric units ----------------

    private val metric = s.copy(metric = true, speedAlertKmh = 25.0, tempAlarmC = 60.0)

    @Test
    fun metricSpeedAlertSaysKmh() {
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 80, metric)
        // 26.4 km/h = 16.4 mph; spoken in km/h
        assertEquals(listOf("Speed 26"), texts(a.evaluate(500, wheel().copy(speedKmh = 26.4), true, 80, metric)))
    }

    @Test
    fun metricDistanceReportEveryKm() {
        val a = RideAlerts()
        a.evaluate(0, wheel(mph = 12.0, totalKm = 100.0), true, 80, metric)
        assertEquals(emptyList<String>(), texts(a.evaluate(500, wheel(mph = 12.0, totalKm = 100.9), true, 80, metric)))
        assertEquals(
            listOf("1.0 kilometers. Speed 19. Battery 95 percent. Phone 80 percent."),
            texts(a.evaluate(1000, wheel(mph = 12.0, totalKm = 101.0), true, 80, metric)),
        )
    }

    @Test
    fun metricTemperatureInCelsius() {
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 80, metric)
        assertEquals(
            listOf("Temperature high. 61 degrees"),
            texts(a.evaluate(500, wheel().copy(temperatureC = 61.0), true, 80, metric)),
        )
    }

    @Test
    fun usSettingTriggersExactlyAtItsValue() {
        // 15 mph saved as km/h must still trigger at exactly 15.0 mph
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 80, s)
        assertEquals(listOf("Speed 15"), texts(a.evaluate(500, wheel(mph = 15.0), true, 80, s)))
    }

    @Test
    fun metricPreflightInWholeKmh() {
        val a = RideAlerts()
        val first = texts(a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p.copy(metric = true)))
        assertTrue(first.any { it.endsWith("kilometers per hour.") })
        val limit = a.tripLimit!!
        assertEquals(Math.floor(limit), limit, 0.0) // whole km/h
        assertEquals(limit, a.tripLimitKmh!!, 1e-9)
        // never above the careful limit worked out in mph (24.x mph)
        assertTrue(limit * RideAlerts.MILES_PER_KM < 25.0)
    }

    @Test
    fun switchingUnitsSetsAFreshLimit() {
        val a = RideAlerts()
        a.evaluate(0, learnedWheel(mph = 0.0), true, 80, p)
        assertEquals(24.0, a.tripLimit!!, 0.001)
        val again = texts(a.evaluate(500, learnedWheel(mph = 0.0), true, 80, p.copy(metric = true)))
        assertTrue(again.any { it.startsWith("Preflight.") && it.endsWith("kilometers per hour.") })
    }

    // ---------------- Quiet when stopped ----------------

    private val quiet = s.copy(onlyWhenMoving = true)

    @Test
    fun batteryStepWaitsUntilMoving() {
        val a = RideAlerts()
        a.evaluate(0, wheel(battery = 91), true, 80, quiet)
        a.evaluate(1000, wheel(battery = 88), true, 80, quiet)
        // stopped: held even after 10 s
        assertEquals(emptyList<String>(), texts(a.evaluate(12_000, wheel(battery = 88), true, 80, quiet)))
        // riding faster than 6 mph: now it speaks
        assertEquals(listOf("Battery 88 percent"), texts(a.evaluate(13_000, wheel(mph = 8.0, battery = 88), true, 80, quiet)))
    }

    @Test
    fun lowBatterySpeaksEvenWhenStopped() {
        val a = RideAlerts()
        a.evaluate(0, wheel(battery = 21), true, 80, quiet)
        a.evaluate(1000, wheel(battery = 19), true, 80, quiet)
        assertEquals(listOf("Battery low. 19 percent"), texts(a.evaluate(12_000, wheel(battery = 19), true, 80, quiet)))
    }

    @Test
    fun timeReportWaitsBelowSixMph() {
        val a = RideAlerts()
        val t = quiet.copy(reportEverySec = 60)
        a.evaluate(0, wheel(mph = 4.0), true, 80, t)
        assertEquals(emptyList<String>(), texts(a.evaluate(61_000, wheel(mph = 4.0), true, 80, t)))
        assertEquals(listOf("Speed 7. Battery 95"), texts(a.evaluate(62_000, wheel(mph = 7.0), true, 80, t)))
    }

    @Test
    fun alarmsStillSpeakWhenStopped() {
        val a = RideAlerts()
        a.evaluate(0, wheel(), true, 80, quiet)
        assertEquals(listOf("Power 85"), texts(a.evaluate(500, wheel(load = 85), true, 80, quiet)))
    }
}
