package org.noobie.app.alerts

import org.noobie.app.wheel.LoadModel
import org.noobie.app.wheel.WheelData
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/** Rider's voice, alert and trip choices. Saved on the phone by SettingsStore. */
data class AlertSettings(
    val voiceOn: Boolean = true,
    /** Say the speed out loud at or above this. */
    val speedAlertMph: Int = 15,
    /** Spoken status report every this many miles. 0 = off. */
    val reportEveryMiles: Double = 1.0,
    /** Short "Speed 14. Battery 82." report every this many seconds while moving. 0 = off. */
    val reportEverySec: Int = 60,
    /**
     * Power alarm: warn when the motor load (PWM) reaches this percent. 0 = off.
     * 80 % load = 20 % safety margin (EUC World's default). Helps prevent cut-outs.
     */
    val powerAlarmPercent: Int = 80,
    /** Temperature alarm in °F. 0 = off. 140 °F is EUC World's default. */
    val tempAlarmF: Int = 140,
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
)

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
 *  - Every N miles: miles, speed, wheel battery, phone battery.
 *  - Every N seconds while moving (faster than 2 mph): "Speed 14. Battery 82."
 *    Skipped if anything else is being said at that moment.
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

    /** The current preflight limit in whole mph (null = not set yet). Read by the screens. */
    var tripLimitMph: Double? = null
        private set
    private var stoppedSinceMs = Long.MIN_VALUE
    private var refreshedThisStop = false

    /** Start over: the next reading sets a fresh preflight limit (call when a trip starts). */
    fun resetPreflight() {
        tripLimitMph = null
        stoppedSinceMs = Long.MIN_VALUE
        refreshedThisStop = false
    }

    private var batteryStep = -1
    private var pendingStep = -1
    private var pendingSince = 0L

    private var startTotalKm = -1.0
    private var nextReportMiles = 0.0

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
            val mph = d.speedKmh * MILES_PER_KM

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
            val hardMph = d.safeSpeedKmh(alarmPct, LoadModel.HARD_PUSH_A)?.let { floor(it * MILES_PER_KM) }
            if (s.preflightLimit && hardMph != null) {
                val limit = tripLimitMph
                when {
                    limit == null -> {
                        tripLimitMph = hardMph
                        out += Message(
                            "Preflight. Battery ${d.batteryPercent} percent. " +
                                "Suggested tiltback ${hardMph.toInt()} miles per hour."
                        )
                    }
                    mph < STOP_MPH -> {
                        if (stoppedSinceMs == Long.MIN_VALUE) stoppedSinceMs = now
                        if (!refreshedThisStop && now - stoppedSinceMs >= STOP_HOLD_MS) {
                            refreshedThisStop = true
                            if (hardMph != limit) {
                                tripLimitMph = hardMph
                                out += Message("Limit updated. Suggested tiltback ${hardMph.toInt()}.")
                            }
                        }
                    }
                    else -> {
                        stoppedSinceMs = Long.MIN_VALUE
                        refreshedThisStop = false
                        if (hardMph < limit) {
                            tripLimitMph = hardMph
                            out += Message("Limit lowered to ${hardMph.toInt()}.")
                        }
                    }
                }
            }

            // ---- Over the limit / safe speed warning ----
            val safeMph = d.safeSpeedKmh(alarmPct)?.let { it * MILES_PER_KM }
            val limitMph = if (s.preflightLimit) tripLimitMph else safeMph
            var safeWarnNow = false
            if (s.safeSpeedVoice && !powerAlarmNow && limitMph != null && mph >= limitMph) {
                safeWarnNow = true
                if (lastSafeAlertMs == Long.MIN_VALUE || now - lastSafeAlertMs >= SAFE_REPEAT_MS) {
                    val n = limitMph.roundToInt()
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
            val tempF = d.temperatureC * 9.0 / 5.0 + 32.0
            if (s.tempAlarmF > 0 && tempF >= s.tempAlarmF &&
                (lastTempAlertMs == Long.MIN_VALUE || now - lastTempAlertMs >= TEMP_REPEAT_MS)
            ) {
                out += Message("Temperature high. ${tempF.roundToInt()} degrees", urgent = !powerAlarmNow)
                lastTempAlertMs = now
            }

            // ---- Speed alert (skipped while the power alarm is sounding, so power is heard) ----
            if (!powerAlarmNow && !safeWarnNow && s.speedAlertMph > 0 && mph >= s.speedAlertMph &&
                (lastSpeedAlertMs == Long.MIN_VALUE || now - lastSpeedAlertMs >= SPEED_REPEAT_MS)
            ) {
                out += Message("Speed ${mph.roundToInt()}", urgent = true)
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
                    } else if (now - pendingSince >= BATTERY_HOLD_MS) {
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
            if (startTotalKm < 0) {
                startTotalKm = d.totalKm
                nextReportMiles = s.reportEveryMiles
            }
            val miles = (d.totalKm - startTotalKm) * MILES_PER_KM
            if (s.reportEveryMiles > 0 && miles >= nextReportMiles) {
                val phone = if (phoneBattery >= 0) " Phone $phoneBattery percent." else ""
                out += Message(
                    "${oneDecimal(miles)} miles. Speed ${mph.roundToInt()}. " +
                        "Battery ${d.batteryPercent} percent.$phone"
                )
                while (nextReportMiles <= miles) nextReportMiles += s.reportEveryMiles
            }

            // ---- Time reports (speed + battery), only while moving ----
            if (s.reportEverySec > 0) {
                if (lastTimeReportMs == Long.MIN_VALUE) {
                    lastTimeReportMs = now // start counting from the first reading
                } else if (now - lastTimeReportMs >= s.reportEverySec * 1000L &&
                    mph >= MOVING_MPH && out.isEmpty()
                ) {
                    val safePart = if (s.safeSpeedVoice && limitMph != null) {
                        (if (s.preflightLimit) " Limit " else " Safe ") + "${limitMph.roundToInt()}."
                    } else {
                        ""
                    }
                    out += Message("Speed ${mph.roundToInt()}.$safePart Battery ${d.batteryPercent}")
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

        private fun oneDecimal(v: Double) = String.format(Locale.US, "%.1f", v)
    }
}
