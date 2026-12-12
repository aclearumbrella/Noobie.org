package org.noobie.app.alerts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.trips.ChargeHistoryStore
import org.noobie.app.trips.ChargeSession
import org.noobie.app.wheel.ChargeEstimator
import org.noobie.app.wheel.WheelData

/**
 * Charging screen. While the wheel is parked, switched on and connected, Noobie spots charging and
 * shows battery %, charging speed and time to 80 %, 90 % and full. It says "Battery 80 percent",
 * "90 percent" and "Battery 100 percent. Topping up…" as they're reached (many riders stop at 80-90 %
 * to spare the battery), then "should be full" when the voltage levels off. Every charge is saved to
 * the charging history, and one that's slower or finishes lower than usual is flagged.
 */
object Charging {

    private val estimator = ChargeEstimator()
    private val _state = MutableStateFlow<ChargeEstimator.Estimate?>(null)
    /** null or not charging = nothing to show. */
    val state: StateFlow<ChargeEstimator.Estimate?> = _state.asStateFlow()

    private val announced = mutableSetOf<Int>()
    private var wasCharging = false

    /** The charge being watched now, for the charging history. */
    private var session: ChargeSession? = null
    private var lastSeenMs = 0L

    private const val TOPPED = 101

    /** Call about once a second from the ride service. */
    fun update(nowMs: Long, data: WheelData?, live: Boolean) {
        if (data == null || !live || !data.voltageKnown) {
            // Lost the wheel mid-charge: save what we saw.
            if (wasCharging) finish(lastSeenMs)
            estimator.reset()
            _state.value = null
            wasCharging = false
            return
        }
        lastSeenMs = nowMs
        val e = estimator.update(nowMs, data.speedKmh, data.voltage, data.currentA, data.batteryPercent)
        _state.value = e.takeIf { it.charging }
        if (e.charging && !wasCharging) {
            announced.clear()
            // Don't announce targets that were already passed when charging started.
            listOf(80, 90, 100).filter { e.percent >= it }.forEach { announced.add(it) }
            session = ChargeSession(
                startMs = nowMs, endMs = nowMs, wheel = data.wheelName,
                startPct = e.percent, endPct = e.percent, startV = data.voltage, peakV = data.voltage,
                reach80Ms = if (e.percent >= 80) nowMs else null,
            )
            Voice.speak("Charging. Battery ${e.percent} percent.")
        }
        if (e.charging) {
            session = session?.let { s ->
                s.copy(
                    endMs = nowMs, endPct = e.percent, peakV = maxOf(s.peakV, data.voltage),
                    reach80Ms = s.reach80Ms ?: nowMs.takeIf { e.percent >= 80 },
                    topped = s.topped || e.topped,
                )
            }
            for (target in listOf(80, 90)) {
                if (e.percent >= target && announced.add(target)) Voice.speak("Battery $target percent.")
            }
            // At 100 % Noobie's scale may run ahead of the charger (KingSong: 100 % at 82.5 V,
            // the charger goes on to about 84 V): say so, then say when the voltage levels off.
            if (e.percent >= 100 && announced.add(100)) {
                Voice.speak("Battery 100 percent. Topping up: leave the charger on until its light turns green.")
            }
            if (e.topped && announced.add(TOPPED)) {
                Voice.speak("Battery should be full now. Check that the charger light is green.")
            }
        } else if (wasCharging) {
            val flags = finish(nowMs)
            Voice.speak("Charger unplugged. Battery ${e.percent} percent." + flags.joinToString("") { " $it" })
        }
        wasCharging = e.charging
    }

    /** Ends the current charge and saves it; returns its flags (empty = a normal charge). */
    private fun finish(endMs: Long): List<String> {
        val s = session ?: return emptyList()
        session = null
        return try {
            ChargeHistoryStore.add(s.copy(endMs = maxOf(s.endMs, endMs)))
        } catch (_: Exception) {
            emptyList()
        }
    }
}
