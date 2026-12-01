package org.noobie.app.wheel

/**
 * One snapshot of what the wheel is reporting.
 * Stored in metric (km/h, km, °C) because that is what wheels send.
 * The screens convert to mph, miles and °F for display.
 */
data class WheelData(
    val wheelName: String = "",
    val connected: Boolean = false,
    /** true = numbers come from a real wheel; false = pretend wheel. */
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
    val batteryPercent: Int = 0,
    val voltage: Double = 0.0,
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
    val model: String = "",
    val firmware: String = "",
    /** Pack voltage class used for battery %, e.g. 84 for a 20-cell wheel. 0 = unknown. */
    val voltageClass: Int = 0,
    /** true when the voltage class was guessed from the voltage, not the model. */
    val batteryGuessed: Boolean = false,

    /** When the last live packet arrived (ms since 1970), 0 = never. */
    val updatedAtMs: Long = 0L,
) {
    /** Power in watts = volts × amps. */
    val powerW: Double get() = voltage * currentA
}
