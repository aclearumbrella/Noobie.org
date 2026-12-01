package org.noobie.app.wheel

import kotlin.math.abs

/**
 * Learns how hard YOUR wheel works, to predict a "safe speed".
 *
 * The motor needs voltage for two things: spinning (grows with speed) and pushing (grows with current).
 * Load (PWM) is that need divided by the battery voltage that's available:
 *
 *     load % = 100 × (k × speed + r × current) / voltage
 *
 * k and r are learned while riding with a least-squares fit that slowly forgets old data,
 * so it follows changes (cold, tire pressure). The battery's voltage drop under load
 * ("sag", volts per amp) is learned the same way.
 *
 * Safe speed = the speed where load would reach the power alarm while pushing with
 * ASSUMED_PUSH_A amps (a firm acceleration), at the battery's present resting voltage.
 *
 * Pure Kotlin (no Android) so it is tested on any computer.
 */
class LoadModel(
    k: Double = 0.0,
    r: Double = 0.0,
    sag: Double = DEFAULT_SAG,
    samples: Int = 0,
) {
    /** Volts per km/h. 0 = not learned yet. */
    var k = k
        private set
    /** Volts per amp of push. */
    var r = r
        private set
    /** Battery voltage drop per amp. */
    var sag = sag
        private set
    /** How many good riding samples the model has seen (including earlier rides). */
    var samples = samples
        private set

    val ready: Boolean get() = k > 0 && samples >= MIN_SAMPLES

    // Decayed sums for the load fit: y = k*s + r*i, where y = load × V / 100
    private var sSS = 0.0
    private var sSI = 0.0
    private var sII = 0.0
    private var sSY = 0.0
    private var sIY = 0.0
    private var fresh = 0

    // Decayed sums for the sag fit: V = v0 - sag*i
    private var n = 0.0
    private var sI = 0.0
    private var sV = 0.0
    private var sI2 = 0.0
    private var sIV = 0.0

    /** Feed one live reading. */
    fun update(speedKmh: Double, currentA: Double, voltage: Double, loadPct: Int) {
        if (voltage <= 0) return

        // ---- Sag fit (any speed) ----
        n = n * SAG_DECAY + 1
        sI = sI * SAG_DECAY + currentA
        sV = sV * SAG_DECAY + voltage
        sI2 = sI2 * SAG_DECAY + currentA * currentA
        sIV = sIV * SAG_DECAY + currentA * voltage
        val varI = sI2 / n - (sI / n) * (sI / n)
        if (n > 30 && varI > 4.0) { // needs a real spread of currents (some riding)
            val slope = (sIV / n - (sI / n) * (sV / n)) / varI
            val newSag = -slope
            if (newSag in 0.02..0.6) sag = newSag
        }

        // ---- Load fit (only while really moving, with a load reading) ----
        if (speedKmh < MIN_SPEED_KMH || loadPct <= 0) return
        val y = loadPct * voltage / 100.0
        sSS = sSS * DECAY + speedKmh * speedKmh
        sSI = sSI * DECAY + speedKmh * currentA
        sII = sII * DECAY + currentA * currentA
        sSY = sSY * DECAY + speedKmh * y
        sIY = sIY * DECAY + currentA * y
        samples++
        fresh++

        // Need enough fresh data from THIS ride before replacing a saved fit.
        if (fresh < MIN_SAMPLES) return
        val det = sSS * sII - sSI * sSI
        if (abs(det) < 1e-6) return
        val newK = (sSY * sII - sIY * sSI) / det
        val newR = (sIY * sSS - sSY * sSI) / det
        if (newK in 0.2..5.0 && newR in 0.0..2.0) {
            k = newK
            r = newR
        }
    }

    /** Predicted load % for a speed and current at a battery resting voltage. */
    fun predictLoad(speedKmh: Double, currentA: Double, restVoltage: Double): Double? {
        if (!ready || restVoltage <= 0) return null
        val v = restVoltage - sag * currentA
        if (v <= 0) return null
        return 100.0 * (k * speedKmh + r * currentA) / v
    }

    /** Speed (km/h) where load reaches alarmPct while pushing pushA amps. Null = still learning. */
    fun safeSpeedKmh(restVoltage: Double, alarmPct: Int, pushA: Double = ASSUMED_PUSH_A): Double? {
        if (!ready || restVoltage <= 0 || alarmPct <= 0) return null
        val a = pushA
        val s = ((alarmPct / 100.0) * (restVoltage - sag * a) - r * a) / k
        return if (s > 0) s else 0.0
    }

    companion object {
        const val DEFAULT_SAG = 0.15
        const val ASSUMED_PUSH_A = 15.0
        /** Hard push used for the preflight limit (ride 1 peaked at 22 A). */
        const val HARD_PUSH_A = 20.0
        const val MIN_SPEED_KMH = 8.0
        const val MIN_SAMPLES = 50
        /** Forget old riding data slowly (about 5,000 samples, roughly 30 minutes). */
        const val DECAY = 0.9998
        /** Sag follows the battery more quickly (about 1,000 samples). */
        const val SAG_DECAY = 0.999

        /**
         * Starting point for a KingSong S18, learned from Sean's ride on Dec 1, 2026
         * (1.5 mi, 34 °F; fit within about 1 load point on average).
         */
        fun kingSongS18Prior() = LoadModel(k = 1.292, r = 0.278, sag = 0.144, samples = MIN_SAMPLES)
    }
}
