package org.noobie.app.wheel

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pretend wheel for building and testing without a real EUC.
 *
 * Sends made-up but realistic readings 5 times a second.
 * Loosely modelled on a 20-cell (84 V max) wheel like the KingSong S18.
 * Speed rises and falls in a slow 40-second wave between 0 and ~22 km/h,
 * so it crosses the 20 km/h alarm now and then (to test the warning color).
 */
class FakeWheel(
    private val tickMs: Long = 200L,
) {
    fun readings(): Flow<WheelData> = flow {
        val dt = tickMs / 1000.0       // seconds per tick
        var t = 0.0                    // seconds since start
        var battery = 95.0             // percent
        var temperature = 15.0         // °C
        var tripKm = 0.0
        var topKmh = 0.0
        var movingSeconds = 0.0
        var movingKm = 0.0

        while (true) {
            val wave = (sin(2 * PI * t / 40.0) + 1.0) / 2.0          // 0..1
            val speed = max(0.0, wave * 22.0 + Random.nextDouble(-0.4, 0.4))
            val km = speed * dt / 3600.0

            tripKm += km
            topKmh = max(topKmh, speed)
            if (speed > 1.0) {
                movingSeconds += dt
                movingKm += km
            }
            battery = max(0.0, battery - km * 1.5)                     // ~1.5 % per km
            val current = speed * 0.45 + Random.nextDouble(0.0, 0.6)  // amps
            temperature = min(45.0, temperature + current * 0.0004)
            val voltage = 66.0 + 18.0 * battery / 100.0 - current * 0.09

            emit(
                WheelData(
                    wheelName = "Pretend wheel",
                    connected = true,
                    speedKmh = speed,
                    topSpeedKmh = topKmh,
                    avgSpeedKmh = if (movingSeconds > 0) movingKm / (movingSeconds / 3600.0) else 0.0,
                    alarmSpeedKmh = 20.0,
                    batteryPercent = battery.roundToInt(),
                    voltage = voltage,
                    currentA = current,
                    temperatureC = temperature,
                    tripKm = tripKm,
                )
            )
            t += dt
            delay(tickMs)
        }
    }
}
