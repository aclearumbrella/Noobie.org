package org.noobie.app.alerts

import org.noobie.app.wheel.WheelData
import java.util.Locale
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
)

/**
 * Decides WHAT to say and WHEN. Pure Kotlin (no Android), so it is tested on any computer.
 * Call evaluate() about twice a second; it returns the messages to speak now.
 *
 * Rules (most urgent first):
 *  - POWER: motor load at or above the power alarm: "Power 85", every 2 s while over.
 *    This is the most important alarm: high load is what leads to cut-outs.
 *  - SAFE SPEED: at or above the speed where load would reach the power alarm under a firm push:
 *    "Safe speed 25", every 5 s. (Model learned from riding; see LoadModel.)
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

            // ---- Safe speed warning ----
            val safeMph = d.safeSpeedKmh(if (s.powerAlarmPercent > 0) s.powerAlarmPercent else 80)
                ?.let { it * MILES_PER_KM }
            var safeWarnNow = false
            if (s.safeSpeedVoice && !powerAlarmNow && safeMph != null && mph >= safeMph) {
                safeWarnNow = true
                if (lastSafeAlertMs == Long.MIN_VALUE || now - lastSafeAlertMs >= SAFE_REPEAT_MS) {
                    out += Message("Safe speed ${safeMph.roundToInt()}", urgent = true)
                    lastSafeAlertMs = now
                }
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
                    val safePart = if (s.safeSpeedVoice && safeMph != null) " Safe ${safeMph.roundToInt()}." else ""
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
        const val BATTERY_HOLD_MS = 10_000L
        const val PHONE_LOW = 15
        const val PHONE_RESET = 20
        const val MOVING_MPH = 2.0

        private fun oneDecimal(v: Double) = String.format(Locale.US, "%.1f", v)
    }
}
