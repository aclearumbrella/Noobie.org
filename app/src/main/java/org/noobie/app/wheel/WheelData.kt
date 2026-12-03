package org.noobie.app.wheel

/**
 * One snapshot of what the wheel is reporting.
 * Stored in metric (km/h, km, °C) because that is what wheels send.
 * The screens convert to mph, miles and °F for display.
 */
data class WheelData(
    val wheelName: String = "",
    val connected: Boolean = false,
    /** true = numbers come from a real wheel; false = empty (no wheel connected yet). */
    val isReal: Boolean = false,

    // Riding
    val speedKmh: Double = 0.0,
    val topSpeedKmh: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    /** Noobie's own speed alarm (settings come in Phase 7). 20 km/h = 12.4 mph. */
    val alarmSpeedKmh: Double = 20.0,
    /** Speed limit the wheel reports (KingSong F6 packet), 0 = unknown. */
    val wheelSpeedLimitKmh: Double = 0.0,
    /** How hard the motor is working, percent (KingSong F5 packet), -1 = unknown. */
    val loadPercent: Int = -1,

    // Battery
    /**
     * Steady battery %: only updated when the wheel is barely pulling power (under 2 A),
     * so it doesn't dip every time you accelerate. Used for the screen and voice.
     */
    val batteryPercent: Int = 0,
    /** Battery % from the voltage right now; drops under load ("voltage sag"). -1 = unknown. */
    val batteryUnderLoadPercent: Int = -1,
    val voltage: Double = 0.0,
    /**
     * false = this wheel doesn't send its real pack voltage (older Begode boards send a 67 V-scale
     * number), so the screens show "—" instead of a wrong voltage. Battery % is still right.
     */
    val voltageKnown: Boolean = true,
    val currentA: Double = 0.0,
    val charging: Boolean = false,

    // Temperature
    val temperatureC: Double = 0.0,
    /** Second temperature sensor (KingSong B9 packet), null = unknown. */
    val temperature2C: Double? = null,
    val fanOn: Boolean = false,

    // Distance and time
    val tripKm: Double = 0.0,
    val totalKm: Double = 0.0,
    /** Seconds counter from the wheel (KingSong B9 packet). */
    val wheelSeconds: Int = 0,

    // Identity
    /** "KingSong", "Begode", "Veteran", "Inmotion"; empty until known. */
    val brand: String = "",
    val model: String = "",
    val firmware: String = "",
    /** Pack voltage class used for battery %, e.g. 84 for a 20-cell wheel. 0 = unknown. */
    val voltageClass: Int = 0,
    /** true when the voltage class was guessed from the voltage, not the model. */
    val batteryGuessed: Boolean = false,

    /** When the last live packet arrived (ms since 1970), 0 = never. */
    val updatedAtMs: Long = 0L,

    // Safe speed model (see LoadModel)
    val modelReady: Boolean = false,
    val loadK: Double = 0.0,
    val loadR: Double = 0.0,
    val sagVPerA: Double = LoadModel.DEFAULT_SAG,
    val modelSamples: Int = 0,
    /** Battery voltage at rest (updated when current is low). 0 = unknown. */
    val restVoltage: Double = 0.0,

    /**
     * Speed correction for this wheel (1.0 = none). Wheels' speedometers often read a few percent
     * high (the V9 about 10 %). Measured from GPS on earlier rides; see SettingsStore.
     * When it isn't 1.0, speed and distance in this snapshot are already corrected.
     */
    val speedFactor: Double = 1.0,
) {
    /**
     * This snapshot with speed and distance corrected to real-world values.
     * The Safe speed model itself always learns from the wheel's own (uncorrected) numbers.
     */
    fun corrected(factor: Double): WheelData =
        if (factor == 1.0) this
        else copy(
            speedKmh = speedKmh * factor,
            topSpeedKmh = topSpeedKmh * factor,
            avgSpeedKmh = avgSpeedKmh * factor,
            tripKm = tripKm * factor,
            totalKm = totalKm * factor,
            speedFactor = factor,
        )

    /**
     * Speed (km/h) where load would reach alarmPct under a firm push, at the battery's present level.
     * Null while the model is still learning.
     */
    fun safeSpeedKmh(alarmPct: Int, pushA: Double = LoadModel.ASSUMED_PUSH_A): Double? =
        if (!modelReady) null
        else LoadModel(loadK, loadR, sagVPerA, modelSamples).safeSpeedKmh(restVoltage, alarmPct, pushA)
            ?.let { it * speedFactor } // in the same (corrected) speed as the screen shows

    /** Power in watts = volts × amps. */
    val powerW: Double get() = voltage * currentA
}
