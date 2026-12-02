package org.noobie.app.alerts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Values worked out in the background service that the screens also show. */
object RideState {

    private val _tripLimitKmh = MutableStateFlow<Double?>(null)

    /**
     * Current preflight limit / suggested tiltback in km/h (null = not set yet).
     * It is a whole number in the rider's units (e.g. 24 mph), stored here in km/h.
     */
    val tripLimitKmh: StateFlow<Double?> = _tripLimitKmh.asStateFlow()

    fun setTripLimit(kmh: Double?) {
        _tripLimitKmh.value = kmh
    }
}
