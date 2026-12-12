package org.noobie.app.wheel

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Works out whether a parked wheel is charging, how fast, and how long until 80 %, 90 % and full.
 *
 * Charging is spotted three ways, so it works whether or not the wheel reports charging current:
 *  - the wheel reports current flowing INTO the battery (−0.5 A or more) for 10 s, or
 *  - the voltage JUMPS 0.25 V or more while parked AND is still climbing 5 minutes later (a jump
 *    alone isn't enough: putting the wheel on its kickstand also makes the voltage jump, because the
 *    motor stops working, Dec 6, 2026 on the V9; but then it levels off within a minute or two), or
 *  - the voltage keeps climbing: 0.6 V over 4+ minutes AND still 0.1 V in the last 2 minutes.
 * After a ride the voltage also creeps back up for a few minutes ("rebound"), but that is slow
 * and slows down further, so it doesn't pass these tests.
 * Riding off, or the voltage dropping 0.3 V from its peak (charger unplugged), ends it.
 *
 * Only works while the wheel is switched on and connected; many wheels also charge while off.
 */
class ChargeEstimator {

    data class Estimate(
        val charging: Boolean,
        val percent: Int,
        /** Battery points per hour; null until there are 5 minutes of charging to measure. */
        val ratePerHour: Double? = null,
        val minutesTo80: Int? = null,
        val minutesTo90: Int? = null,
        val minutesToFull: Int? = null,
        /** The voltage has levelled off at 100 %: the charger is finishing (see [TOPPED_MS]). */
        val topped: Boolean = false,
        /** Highest voltage seen this charge. */
        val peakVoltage: Double = 0.0,
    ) {
        val full: Boolean get() = topped
        /**
         * Noobie shows 100 % but the charger is still working. On KingSong, Noobie's % reaches 100 at
         * 4.125 V per cell (82.5 V on an 84 V wheel) while the charger keeps going to about 84 V and
         * balances the cells (Dec 12, 2026: app at 100 %, charger light still red).
         */
        val toppingUp: Boolean get() = percent >= 100 && !topped
    }

    private data class Sample(val ms: Long, val voltage: Double, val percent: Int)

    private val window = ArrayDeque<Sample>()
    /** Charging-only samples for the charge speed: a longer stretch than [window], so the whole-number
     * battery % has enough steps in it for a steady estimate (Dec 8, 2026 S18 charge: with 10 minutes
     * the "time to 90 %" swung between 54 and 109 min). */
    private val rateWindow = ArrayDeque<Sample>()
    private var charging = false
    private var negCurrentSinceMs: Long? = null
    private var peakVoltage = 0.0
    private var jumpAtMs: Long? = null
    private var jumpVoltage = 0.0
    private var at100SinceMs: Long? = null
    private var topped = false

    fun reset() {
        window.clear()
        rateWindow.clear()
        charging = false
        negCurrentSinceMs = null
        peakVoltage = 0.0
        jumpAtMs = null
        at100SinceMs = null
        topped = false
    }

    fun update(nowMs: Long, speedKmh: Double, voltage: Double, currentA: Double?, percent: Int): Estimate {
        if (abs(speedKmh) >= PARKED_KMH || voltage <= 0) {
            reset()
            return Estimate(false, percent)
        }
        window.addLast(Sample(nowMs, voltage, percent))
        while (window.isNotEmpty() && nowMs - window.first().ms > WINDOW_MS) window.removeFirst()

        // 1) Current flowing in.
        if (currentA != null && currentA <= -CHARGE_CURRENT_A) {
            if (negCurrentSinceMs == null) negCurrentSinceMs = nowMs
        } else {
            negCurrentSinceMs = null
        }
        val byCurrent = negCurrentSinceMs?.let { nowMs - it >= CURRENT_CONFIRM_MS } ?: false

        // 2) Plug-in jump: the voltage rises ABOVE the highest it was in the previous 10 s.
        // (Compared with that peak, not the last reading: on Dec 5, 2026 a one-second dip while
        // parking, 81.06 → 80.48 → 81.07 V, looked like a 0.6 V "jump" against the last reading.)
        val before = window.filter { it.ms < nowMs && nowMs - it.ms <= JUMP_BASELINE_MS }
        val byJump = before.size >= 2 && before.last().let { nowMs - it.ms <= JUMP_WINDOW_MS } &&
            voltage - before.maxOf { it.voltage } >= JUMP_V
        // 3) Steady climb that isn't slowing down.
        val minV = window.minOf { it.voltage }
        val minAt = window.first { it.voltage == minV }.ms
        val twoMinAgo = window.lastOrNull { nowMs - it.ms >= RECENT_MS }
        val byVoltage = voltage - minV >= RISE_V && nowMs - minAt >= RISE_MIN_MS &&
            twoMinAgo != null && voltage - twoMinAgo.voltage >= RECENT_RISE_V
        if (byJump && jumpAtMs == null) {
            jumpAtMs = nowMs
            jumpVoltage = voltage
        }
        // A jump is confirmed only if the voltage keeps rising afterwards, like a charger makes it.
        val jumpConfirmed = jumpAtMs?.let { at ->
            nowMs - at >= JUMP_CONFIRM_MS && voltage - jumpVoltage >= JUMP_CONFIRM_RISE_V &&
                twoMinAgo != null && voltage - twoMinAgo.voltage >= JUMP_RECENT_RISE_V
        } ?: false
        // Gave up waiting: forget the jump (the next real plug-in can start a new one).
        jumpAtMs?.let { if (nowMs - it > JUMP_GIVE_UP_MS && !jumpConfirmed) jumpAtMs = null }
        val byVoltageOrJump = byVoltage || jumpConfirmed

        if (!charging && (byCurrent || byVoltageOrJump)) {
            charging = true
            peakVoltage = voltage
            rateWindow.clear()
            rateWindow.addAll(window) // the climb that got us here is charging too
        } else if (charging) {
            rateWindow.addLast(Sample(nowMs, voltage, percent))
            while (nowMs - rateWindow.first().ms > RATE_WINDOW_MS) rateWindow.removeFirst()
        }
        if (charging) {
            if (voltage > peakVoltage) peakVoltage = voltage
            // Charger unplugged: voltage sags back from its peak (and no charging current).
            if (peakVoltage - voltage >= UNPLUG_DROP_V && !byCurrent) {
                charging = false
                at100SinceMs = null
                topped = false
                rateWindow.clear()
                window.clear()
                window.addLast(Sample(nowMs, voltage, percent))
                return Estimate(false, percent)
            }
        }
        if (!charging) return Estimate(false, percent)

        // Topped: at 100 % for 15+ minutes and the voltage has stopped climbing (under 0.05 V in
        // the last 15 minutes): the charger has reached its final voltage and is finishing.
        if (percent >= 100) {
            if (at100SinceMs == null) at100SinceMs = nowMs
            val ago = rateWindow.lastOrNull { nowMs - it.ms >= TOPPED_MS }
            if (!topped && nowMs - at100SinceMs!! >= TOPPED_MS && ago != null &&
                voltage - ago.voltage < TOPPED_RISE_V
            ) topped = true
        } else if (!topped) {
            at100SinceMs = null
        }

        val (rate, exact) = progress(voltage, percent)
        fun minutesTo(target: Int): Int? {
            if (percent >= target) return 0
            val r = rate ?: return null
            if (r < MIN_RATE) return null
            return ((target - exact).coerceAtLeast(0.0) / r * 60).roundToInt()
        }
        return Estimate(true, percent, rate, minutesTo(80), minutesTo(90), minutesTo(100), topped, peakVoltage)
    }

    /**
     * Charge speed in battery points per hour over the last 30 minutes of charging (null until there
     * are 5 minutes of data), and the battery % with decimals, for the "time to" estimates.
     * Measured on the VOLTAGE, which changes smoothly, then turned into points with how many points
     * per volt this wheel shows. Whole-number % alone made "time to 90 %" jump around (Dec 8, 2026
     * S18 charge: 54 to 109 min); voltage-based, the predicted finish moved under 1.5 min per minute.
     * Falls back to the whole-number % if the voltage hasn't moved enough to measure points per volt.
     */
    private fun progress(voltage: Double, percent: Int): Pair<Double?, Double> {
        val w = rateWindow
        if (w.size < 3) return null to percent.toDouble()
        val t0 = w.first().ms
        if (w.last().ms - t0 < RATE_MIN_MS) return null to percent.toDouble()
        val hours = w.map { (it.ms - t0) / 3_600_000.0 }
        val volts = w.map { it.voltage }
        val pcts = w.map { it.percent.toDouble() }
        val vRange = volts.maxOrNull()!! - volts.minOrNull()!!
        if (vRange >= MIN_V_RANGE_FOR_SCALE) {
            val vPerHour = slope(hours, volts)
            val pctPerVolt = slope(volts, pcts)
            if (vPerHour != null && pctPerVolt != null && pctPerVolt > 0) {
                // Where the line through (volts, %) puts the battery right now, kept within ±1 point.
                val exact = (pcts.average() + pctPerVolt * (voltage - volts.average()))
                    .coerceIn(percent - 1.0, percent + 1.0)
                return (vPerHour * pctPerVolt).takeIf { it > 0 } to exact
            }
        }
        return slope(hours, pcts)?.takeIf { it > 0 } to percent.toDouble()
    }

    /** Least-squares slope of ys against xs; null if xs don't vary. */
    private fun slope(xs: List<Double>, ys: List<Double>): Double? {
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            num += (xs[i] - mx) * (ys[i] - my)
            den += (xs[i] - mx) * (xs[i] - mx)
        }
        return if (den > 0) num / den else null
    }

    companion object {
        const val PARKED_KMH = 1.0
        const val CHARGE_CURRENT_A = 0.5
        const val CURRENT_CONFIRM_MS = 10_000L
        const val RISE_V = 0.6
        const val RISE_MIN_MS = 240_000L
        const val RECENT_MS = 120_000L
        const val RECENT_RISE_V = 0.1
        const val JUMP_V = 0.25
        const val JUMP_WINDOW_MS = 3_000L
        const val JUMP_BASELINE_MS = 10_000L
        /** After a jump, wait this long and require the voltage to still be rising. */
        const val JUMP_CONFIRM_MS = 300_000L
        const val JUMP_CONFIRM_RISE_V = 0.15
        const val JUMP_RECENT_RISE_V = 0.05
        const val JUMP_GIVE_UP_MS = 600_000L
        const val UNPLUG_DROP_V = 0.3
        const val WINDOW_MS = 10 * 60_000L
        const val RATE_MIN_MS = 5 * 60_000L
        const val RATE_WINDOW_MS = 30 * 60_000L
        /** At 100 % this long with the voltage flat = topped. */
        const val TOPPED_MS = 15 * 60_000L
        const val TOPPED_RISE_V = 0.05
        /** Volts the charge must have climbed before points-per-volt can be measured. */
        const val MIN_V_RANGE_FOR_SCALE = 0.3
        /** Below this many points per hour, an ETA would be meaningless. */
        const val MIN_RATE = 1.0

        /** "1 h 05 min" / "42 min". */
        fun duration(minutes: Int): String =
            if (minutes >= 60) "${minutes / 60} h ${"%02d".format(minutes % 60)} min" else "$minutes min"
    }
}
