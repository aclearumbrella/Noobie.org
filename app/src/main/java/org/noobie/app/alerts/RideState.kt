package org.noobie.app.alerts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Values worked out in the background service that the screens also show. */
object RideState {

    private val _tripLimitMph = MutableStateFlow<Double?>(null)

    /** Current preflight limit / suggested tiltback in whole mph (null = not set yet). */
    val tripLimitMph: StateFlow<Double?> = _tripLimitMph.asStateFlow()

    fun setTripLimit(mph: Double?) {
        _tripLimitMph.value = mph
    }
}
