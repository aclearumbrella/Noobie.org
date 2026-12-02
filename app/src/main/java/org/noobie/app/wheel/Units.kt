package org.noobie.app.wheel

import kotlin.math.roundToInt

/**
 * Converts the wheel's metric numbers for display and voice.
 * Inside the app everything is km, km/h and °C; the rider picks US (mph, mi, °F) or metric.
 */
object Units {
    const val MILES_PER_KM = 0.621371

    fun kmhToMph(kmh: Double): Double = kmh * MILES_PER_KM
    fun kmToMiles(km: Double): Double = km * MILES_PER_KM
    fun celsiusToF(c: Double): Double = c * 9.0 / 5.0 + 32.0
    fun fToCelsius(f: Double): Double = (f - 32.0) * 5.0 / 9.0

    // ---- In the rider's units ----

    /** Speed in km/h or mph. */
    fun speed(kmh: Double, metric: Boolean): Double = if (metric) kmh else kmh * MILES_PER_KM

    /** A speed in the rider's units, back to km/h. */
    fun speedToKmh(value: Double, metric: Boolean): Double = if (metric) value else value / MILES_PER_KM

    /** Distance in km or miles. */
    fun distance(km: Double, metric: Boolean): Double = if (metric) km else km * MILES_PER_KM

    /** Temperature in °C or °F. */
    fun temp(c: Double, metric: Boolean): Double = if (metric) c else celsiusToF(c)

    /** A temperature in the rider's units, back to °C. */
    fun tempToC(value: Double, metric: Boolean): Double = if (metric) value else fToCelsius(value)

    /** A km/h setting as the whole number the rider sees (e.g. 24.14 km/h -> 15 in mph). */
    fun wholeSpeed(kmh: Double, metric: Boolean): Int = speed(kmh, metric).roundToInt()

    /** A °C setting as the whole number the rider sees. */
    fun wholeTemp(c: Double, metric: Boolean): Int = temp(c, metric).roundToInt()

    fun speedUnit(metric: Boolean) = if (metric) "km/h" else "mph"
    fun distanceUnit(metric: Boolean) = if (metric) "km" else "mi"
    fun tempUnit(metric: Boolean) = if (metric) "°C" else "°F"

    /** Spoken unit names. */
    fun speedWords(metric: Boolean) = if (metric) "kilometers per hour" else "miles per hour"
    fun distanceWords(metric: Boolean) = if (metric) "kilometers" else "miles"
}
