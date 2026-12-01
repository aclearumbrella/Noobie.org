package org.noobie.app.wheel

/** Converts the wheel's metric numbers for display. */
object Units {
    private const val MILES_PER_KM = 0.621371

    fun kmhToMph(kmh: Double): Double = kmh * MILES_PER_KM
    fun kmToMiles(km: Double): Double = km * MILES_PER_KM
    fun celsiusToF(c: Double): Double = c * 9.0 / 5.0 + 32.0
}
