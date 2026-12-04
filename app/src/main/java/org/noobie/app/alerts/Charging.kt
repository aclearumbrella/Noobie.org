package org.noobie.app.alerts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.wheel.ChargeEstimator
import org.noobie.app.wheel.WheelData

/**
 * Charging screen. While the wheel is parked, switched on and connected, Noobie spots charging and
 * shows battery %, charging speed and time to 80 %, 90 % and full. It says "Battery 80 percent",
 * "90 percent" and "Battery full" as they're reached (many riders stop at 80-90 % to spare the battery).
 */
object Charging {

    private val estimator = ChargeEstimator()
    private val _state = MutableStateFlow<ChargeEstimator.Estimate?>(null)
    /** null or not charging = nothing to show. */
    val state: StateFlow<ChargeEstimator.Estimate?> = _state.asStateFlow()

    private val announced = mutableSetOf<Int>()
    private var wasCharging = false

    /** Call about once a second from the ride service. */
    fun update(nowMs: Long, data: WheelData?, live: Boolean) {
        if (data == null || !live || !data.voltageKnown) {
            estimator.reset()
            _state.value = null
            wasCharging = false
            return
        }
        val e = estimator.update(nowMs, data.speedKmh, data.voltage, data.currentA, data.batteryPercent)
        _state.value = e.takeIf { it.charging }
        if (e.charging && !wasCharging) {
            announced.clear()
            // Don't announce targets that were already passed when charging started.
            listOf(80, 90, 100).filter { e.percent >= it }.forEach { announced.add(it) }
            Voice.speak("Charging. Battery ${e.percent} percent.")
        }
        if (e.charging) {
            for (target in listOf(80, 90, 100)) {
                if (e.percent >= target && announced.add(target)) {
                    Voice.speak(if (target == 100) "Battery full." else "Battery $target percent.")
                }
            }
        } else if (wasCharging) {
            Voice.speak("Charger unplugged. Battery ${e.percent} percent.")
        }
        wasCharging = e.charging
    }
}
