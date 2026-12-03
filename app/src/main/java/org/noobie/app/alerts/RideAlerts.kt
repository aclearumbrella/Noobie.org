package org.noobie.app.alerts

import org.noobie.app.wheel.LoadModel
import org.noobie.app.wheel.Units
import org.noobie.app.wheel.WheelData
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/** Rider's voice, alert and trip choices. Saved on the phone by SettingsStore. */
data class AlertSettings(
    val voiceOn: Boolean = true,
    /** Units the rider sees and hears: false = US (mph, miles, °F), true = metric (km/h, km, °C). */
    val metric: Boolean = false,
    /** Say the speed out loud at or above this (stored in km/h; 24.14 km/h = 15 mph). */
    val speedAlertKmh: Double = 15.0 / Units.MILES_PER_KM,
    /** Spoken status report every this many miles (US) or km (metric). 0 = off. */
    val reportEveryDistance: Double = 1.0,
    /** Short "Speed 14. Battery 82." report every this many seconds while moving. 0 = off. */
    val reportEverySec: Int = 60,
    /**
     * Power alarm: warn when the motor load (PWM) reaches this percent. 0 = off.
     * 80 % load = 20 % safety margin (EUC World's default). Helps prevent cut-outs.
     */
    val powerAlarmPercent: Int = 80,
    /** Temperature alarm in °C (stored in °C; 60 °C = 140 °F, EUC World's default). 0 = off. */
    val tempAlarmC: Double = 60.0,
    /** Record the GPS route during trips. ON by default (Sean's decision, Dec 1 2026). */
    val gpsRoute: Boolean = true,
    /** Start a trip automatically when the wheel connects. */
    val autoStartTrip: Boolean = false,
    /** Say the safe speed in reports, and warn when riding at or above it. */
    val safeSpeedVoice: Boolean = true,
    /** Show street map tiles under routes (needs internet). Off = offline route drawing only. */
    val streetMap: Boolean = true,
    /**
     * Preflight limit: a careful speed limit for the ride (and suggested tiltback), set before riding,
     * fixed while moving (it can only go down), refreshed after a 10 s stop.
     * Off = the live safe speed is shown and spoken as information only.
     */
    val preflightLimit: Boolean = true,
    /**
     * Routine messages (time and distance reports, battery steps above 20 %) wait until you are
     * moving faster than 6 mph / 10 km/h, so the voice stays quiet at lights and while walking the wheel.
     * Alarms and warnings always speak.
     */
    val onlyWhenMoving: Boolean = true,
    /** Show the ride screen over the phone's lock screen. */
    val showOnLockScreen: Boolean = false,

    // ---- For the wheel that is connected now (saved per wheel) ----
    /** Name of the wheel these per-wheel settings belong to; empty = no wheel yet. */
    val wheelName: String = "",
    /** Correct this wheel's speed and distance with its GPS-measured factor. */
    val speedCorrection: Boolean = true,
    /** Real speed ÷ wheel speed, measured from GPS on earlier rides (1.0 = not measured). */
    val speedFactor: Double = 1.0,
    /** How many GPS seconds the factor is based on (needs MIN_CALIBRATION_SECONDS). */
    val speedFactorSeconds: Int = 0,
) {
    /** The factor actually used: only once measured well enough, and only if switched on. */
    val effectiveSpeedFactor: Double
        get() = if (speedCorrection && speedFactorSeconds >= MIN_CALIBRATION_SECONDS) speedFactor else 1.0

    companion object {
        /** About 2 minutes of good GPS while moving before a speed correction is trusted. */
        const val MIN_CALIBRATION_SECONDS = 120
    }
}

/**
 * Decides WHAT to say and WHEN. Pure Kotlin (no Android), so it is tested on any computer.
 * Call evaluate() about twice a second; it returns the messages to speak now.
 *
 * Rules (most urgent first):
 *  - POWER: motor load at or above the power alarm: "Power 85", every 2 s while over.
 *    This is the most important alarm: high load is what leads to cut-outs.
 *  - PREFLIGHT LIMIT (on by default): when the wheel model is ready, announce a careful limit
 *    (safe speed under a HARD push, whole mph) as the suggested tiltback. While moving it stays fixed
 *    and can only go DOWN (battery draining); after a 10 s stop it is refreshed. Riding at or above it:
 *    "Safe limit 24. Going faster risks a cutout." once, then "Limit 24" every 5 s.
 *  - Preflight off: same warning but against the live safe speed (firm push): "Safe speed 25".
 *  - Temperature at or above the alarm: "Temperature high, 141 degrees", every 60 s.
 *  - Connected / "Warning. Wheel connection lost" / "Wheel reconnected" on changes.
 *  - Speed at or above the alert: say the speed, at most every 3 seconds.
 *  - Battery: say it at each 10 % step down. The drop must hold for 10 s first,
 *    because voltage (and so %) dips briefly when you accelerate.
 *    At 20 % and below it is urgent: "Battery low".
 *  - Every N miles (or km): distance, speed, wheel battery, phone battery.
 *  - Every N seconds while moving (faster than 2 mph): "Speed 14. Battery 82."
 *    Skipped if anything else is being said at that moment.
 *  - "Only when moving" (on by default): time and distance reports and battery steps above 20 %
 *    wait until you are faster than 6 mph / 10 km/h.
 *  - Numbers are spoken in the rider's units (mph / km/h, miles / km, °F / °C).
 *  - Phone battery low at 15 % (once, until it is back above 20 %).
 */
class RideAlerts {

    data class Message(val text: String, val urgent: Boolean = false)

    private var wasUp = false
    private var everUp = false

    private var lastSpeedAlertMs = Long.MIN_VALUE
    private var lastPowerAlertMs = Long.MIN_VALUE
    private var lastTempAlertMs = Long.MIN_VALUE
    private var lastSafeAlertMs = Long.MIN_VALUE
    private var overLimit = false

    /** The current preflight limit as a whole number in the rider's units (null = not set yet). */
    var tripLimit: Double? = null
        private set
    private var limitIsMetric = false

    /** The preflight limit in km/h (null = not set yet). Read by the screens. */
    val tripLimitKmh: Double? get() = tripLimit?.let { Units.speedToKmh(it, limitIsMetric) }
    private var stoppedSinceMs = Long.MIN_VALUE
    private var refreshedThisStop = false

    /** Start over: the next reading sets a fresh preflight limit (call when a trip starts). */
    fun resetPreflight() {
        tripLimit = null
        stoppedSinceMs = Long.MIN_VALUE
        refreshedThisStop = false
    }

    private var batteryStep = -1
    private var pendingStep = -1
    private var pendingSince = 0L

    private var startTotalKm = -1.0
    private var nextReport = 0.0
    private var reportMetric = false

    private var phoneWarned = false
    private var lastTimeReportMs = Long.MIN_VALUE

    /**
     * @param linkUp true when the wheel is connected AND sending fresh data.
     * @param phoneBattery phone battery percent, or -1 if unknown.
     */
    fun evaluate(
        now: Long,
        d: WheelData?,
        linkUp: Boolean,
        phoneBattery: Int,
        s: AlertSettings,
    ): List<Message> {
        val out = mutableListOf<Message>()

        // ---- Connection changes ----
        if (linkUp && !wasUp) {
            out += if (everUp) {
                Message("Wheel reconnected", urgent = true)
            } else {
                Message("Wheel connected. Battery ${d?.batteryPercent ?: 0} percent")
            }
            everUp = true
        }
        if (!linkUp && wasUp) {
            out += Message("Warning. Wheel connection lost", urgent = true)
        }
        wasUp = linkUp

        if (linkUp && d != null) {
            val m = s.metric
            val mph = d.speedKmh * MILES_PER_KM
            /** Speed in the rider's units. */
            val spd = Units.speed(d.speedKmh, m)
            // Routine messages wait while stopped or walking the wheel.
            val routineOk = !s.onlyWhenMoving || mph >= QUIET_BELOW_MPH

            // ---- Power alarm (load / PWM) — highest priority ----
            var powerAlarmNow = false
            if (s.powerAlarmPercent > 0 && d.loadPercent >= s.powerAlarmPercent) {
                powerAlarmNow = true
                if (lastPowerAlertMs == Long.MIN_VALUE || now - lastPowerAlertMs >= POWER_REPEAT_MS) {
                    out += Message("Power ${d.loadPercent}", urgent = true)
                    lastPowerAlertMs = now
                }
            }

            // ---- Preflight limit (careful, fixed while moving) ----
            val alarmPct = if (s.powerAlarmPercent > 0) s.powerAlarmPercent else 80
            // Whole number in the rider's units, rounded DOWN (the careful side).
            val hard = d.safeSpeedKmh(alarmPct, LoadModel.HARD_PUSH_A)?.let { floor(Units.speed(it, m)) }
            if (tripLimit != null && limitIsMetric != m) tripLimit = null // units changed: set a fresh one
            if (s.preflightLimit && hard != null) {
                val limit = tripLimit
                when {
                    limit == null -> {
                        tripLimit = hard
                        limitIsMetric = m
                        out += Message(
                            "Preflight. Battery ${d.batteryPercent} percent. " +
                                if (d.speedFactor == 1.0) {
                                    "Suggested tiltback ${hard.toInt()} ${Units.speedWords(m)}."
                                } else {
                                    // Speed is corrected, but the wheel's own app works in the wheel's
                                    // (uncorrected) numbers: say both.
                                    "Limit ${hard.toInt()} ${Units.speedWords(m)}. " +
                                        "In the wheel app, tiltback ${wheelAppNumber(hard, d.speedFactor)}."
                                }
                        )
                    }
                    mph < STOP_MPH -> {
                        if (stoppedSinceMs == Long.MIN_VALUE) stoppedSinceMs = now
                        if (!refreshedThisStop && now - stoppedSinceMs >= STOP_HOLD_MS) {
                            refreshedThisStop = true
                            if (hard != limit) {
                                tripLimit = hard
                                out += Message(
                                    if (d.speedFactor == 1.0) "Limit updated. Suggested tiltback ${hard.toInt()}."
                                    else "Limit updated. ${hard.toInt()}. Wheel app tiltback ${wheelAppNumber(hard, d.speedFactor)}."
                                )
                            }
                        }
                    }
                    else -> {
                        stoppedSinceMs = Long.MIN_VALUE
                        refreshedThisStop = false
                        if (hard < limit) {
                            tripLimit = hard
                            out += Message("Limit lowered to ${hard.toInt()}.")
                        }
                    }
                }
            }

            // ---- Over the limit / safe speed warning ----
            val safe = d.safeSpeedKmh(alarmPct)?.let { Units.speed(it, m) }
            /** Limit (preflight) or live safe speed, in the rider's units. */
            val lim = if (s.preflightLimit) tripLimit else safe
            var safeWarnNow = false
            if (s.safeSpeedVoice && !powerAlarmNow && lim != null && spd >= lim) {
                safeWarnNow = true
                if (lastSafeAlertMs == Long.MIN_VALUE || now - lastSafeAlertMs >= SAFE_REPEAT_MS) {
                    val n = lim.roundToInt()
                    out += when {
                        !s.preflightLimit -> Message("Safe speed $n", urgent = true)
                        !overLimit -> Message("Safe limit $n. Going faster risks a cutout.", urgent = true)
                        else -> Message("Limit $n", urgent = true)
                    }
                    lastSafeAlertMs = now
                }
                overLimit = true
            } else {
                overLimit = false
            }

            // ---- Temperature alarm ----
            if (s.tempAlarmC > 0 && d.temperatureC >= s.tempAlarmC - EPS &&
                (lastTempAlertMs == Long.MIN_VALUE || now - lastTempAlertMs >= TEMP_REPEAT_MS)
            ) {
                val t = Units.temp(d.temperatureC, m).roundToInt()
                out += Message("Temperature high. $t degrees", urgent = !powerAlarmNow)
                lastTempAlertMs = now
            }

            // ---- Speed alert (skipped while the power alarm is sounding, so power is heard) ----
            if (!powerAlarmNow && !safeWarnNow && s.speedAlertKmh > 0 && d.speedKmh >= s.speedAlertKmh - EPS &&
                (lastSpeedAlertMs == Long.MIN_VALUE || now - lastSpeedAlertMs >= SPEED_REPEAT_MS)
            ) {
                out += Message("Speed ${spd.roundToInt()}", urgent = true)
                lastSpeedAlertMs = now
            }

            // ---- Battery steps (10 %), must hold 10 s ----
            val step = d.batteryPercent / 10
            when {
                batteryStep < 0 -> batteryStep = step
                step < batteryStep -> {
                    if (pendingStep != step) {
                        pendingStep = step
                        pendingSince = now
                    } else if (now - pendingSince >= BATTERY_HOLD_MS &&
                        (routineOk || d.batteryPercent <= 20) // low battery always speaks
                    ) {
                        batteryStep = step
                        pendingStep = -1
                        out += if (d.batteryPercent <= 20) {
                            Message("Battery low. ${d.batteryPercent} percent", urgent = true)
                        } else {
                            Message("Battery ${d.batteryPercent} percent")
                        }
                    }
                }
                else -> pendingStep = -1 // back up (voltage recovered): cancel the pending callout
            }

            // ---- Distance reports ----
            val dist = Units.distance(d.totalKm - maxOf(startTotalKm, 0.0), m)
            if (startTotalKm < 0 || reportMetric != m) {
                // First reading, or units changed: count from the next whole step in the new units.
                if (startTotalKm < 0) startTotalKm = d.totalKm
                reportMetric = m
                val now0 = Units.distance(d.totalKm - startTotalKm, m)
                nextReport = if (s.reportEveryDistance > 0) {
                    (floor(now0 / s.reportEveryDistance) + 1) * s.reportEveryDistance
                } else {
                    0.0
                }
            } else if (s.reportEveryDistance > 0 && nextReport <= 0.0) {
                // Reports were just switched on: start from the next whole step, don't speak now.
                nextReport = (floor(dist / s.reportEveryDistance) + 1) * s.reportEveryDistance
            } else if (s.reportEveryDistance > 0 && dist >= nextReport && routineOk) {
                val phone = if (phoneBattery >= 0) " Phone $phoneBattery percent." else ""
                out += Message(
                    "${oneDecimal(dist)} ${Units.distanceWords(m)}. Speed ${spd.roundToInt()}. " +
                        "Battery ${d.batteryPercent} percent.$phone"
                )
                while (nextReport <= dist) nextReport += s.reportEveryDistance
            }

            // ---- Time reports (speed + battery), only while moving ----
            if (s.reportEverySec > 0) {
                if (lastTimeReportMs == Long.MIN_VALUE) {
                    lastTimeReportMs = now // start counting from the first reading
                } else if (now - lastTimeReportMs >= s.reportEverySec * 1000L &&
                    mph >= MOVING_MPH && routineOk && out.isEmpty()
                ) {
                    val safePart = if (s.safeSpeedVoice && lim != null) {
                        (if (s.preflightLimit) " Limit " else " Safe ") + "${lim.roundToInt()}."
                    } else {
                        ""
                    }
                    out += Message("Speed ${spd.roundToInt()}.$safePart Battery ${d.batteryPercent}")
                    lastTimeReportMs = now
                }
            }
        }

        // ---- Phone battery ----
        if (phoneBattery in 0..PHONE_LOW && !phoneWarned) {
            out += Message("Phone battery low. $phoneBattery percent", urgent = true)
            phoneWarned = true
        } else if (phoneBattery > PHONE_RESET) {
            phoneWarned = false
        }

        return if (s.voiceOn) out else emptyList()
    }

    companion object {
        /**
         * A corrected (real) speed limit as the number to type into the wheel's own app,
         * which uses the wheel's uncorrected speed. Rounded DOWN (the careful side).
         */
        fun wheelAppNumber(realLimit: Double, speedFactor: Double): Int =
            floor(realLimit / speedFactor + 1e-6).toInt()

        const val MILES_PER_KM = 0.621371
        const val SPEED_REPEAT_MS = 3_000L
        const val POWER_REPEAT_MS = 2_000L
        const val TEMP_REPEAT_MS = 60_000L
        const val SAFE_REPEAT_MS = 5_000L
        /** Below this you count as stopped (for refreshing the preflight limit). */
        const val STOP_MPH = 0.6
        const val STOP_HOLD_MS = 10_000L
        const val BATTERY_HOLD_MS = 10_000L
        const val PHONE_LOW = 15
        const val PHONE_RESET = 20
        const val MOVING_MPH = 2.0
        /** "Only when moving": routine messages wait below this (6 mph = about 10 km/h, as EUC World). */
        const val QUIET_BELOW_MPH = 6.0
        /** Tiny allowance so a setting converted between units still triggers exactly at its value. */
        private const val EPS = 1e-6

        private fun oneDecimal(v: Double) = String.format(Locale.US, "%.1f", v)
    }
}
