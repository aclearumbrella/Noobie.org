package org.noobie.app.wheel

import kotlin.math.abs
import kotlin.math.roundToInt
import org.noobie.app.wheel.Bytes.s16BE
import org.noobie.app.wheel.Bytes.s32BE
import org.noobie.app.wheel.Bytes.u16BE
import org.noobie.app.wheel.Bytes.u8

/**
 * Begode (formerly Gotway) wheels, also ExtremeBull and other Begode-board wheels.
 *
 * Frames are 24 bytes: 55 AA | 16 data bytes | type (byte 18) | sub (byte 19) | 5A 5A 5A 5A,
 * numbers big end first. They can be split across Bluetooth notifications, so bytes are
 * collected until a whole frame with the 5A 5A 5A 5A footer is in.
 *
 * Begode wheels stream on their own: Noobie sends nothing at all to them.
 *
 * Frame types used (layout from WheelLog, GPL-3.0, checked with WheelLog's recorded packets):
 *   00 live: voltage (on a 67 V scale), speed, trip, phase current, temperature
 *   01 newer boards: the real pack voltage
 *   04 total distance
 *   07 newer boards: battery current, motor temperature, PWM (load)
 *
 * Limits, said plainly:
 *  - Older boards only send voltage on a 67 V scale. Battery % is still right (it is worked out on
 *    that scale, as WheelLog does), but the real pack voltage is unknown, so it shows "—".
 *  - Load (PWM) comes only from newer boards (frame 07). Without it the power alarm can't work,
 *    and Live data says so.
 */
class GotwayDecoder(
    bluetoothName: String = "",
    clock: () -> Long = { System.currentTimeMillis() },
    override val model: LoadModel = LoadModel(),
) : WheelDecoder {
    override val brand = "Begode"
    override var data = WheelData(
        wheelName = bluetoothName, connected = true, isReal = true, brand = "Begode",
        model = "Begode", voltageKnown = false,
    )
        private set

    private val tracker = LiveTracker(clock, model)
    private val frame = FrameCollector()

    private var trueVoltage: Double? = null
    private var batteryCurrent: Double? = null
    private var pwmPercent = -1

    override fun decode(p: ByteArray): Boolean {
        var live = false
        for (b in p) {
            val f = frame.add(b) ?: continue
            when (u8(f, 18)) {
                0x00 -> { liveFrame(f); live = true }
                0x01 -> trueVoltage = u16BE(f, 6) / 10.0
                0x04 -> data = data.copy(totalKm = s32BE(f, 2) / 1000.0)
                0x07 -> {
                    batteryCurrent = abs(s16BE(f, 2)) / 100.0
                    val pwm = abs(s16BE(f, 8))
                    if (pwm > 0) pwmPercent = pwm.coerceAtMost(100)
                    data = data.copy(temperature2C = s16BE(f, 6).toDouble())
                }
            }
        }
        return live
    }

    private fun liveFrame(f: ByteArray) {
        val raw67 = u16BE(f, 2) / 100.0 // voltage on a 67.2 V (16-cell) scale
        val speed = abs(s16BE(f, 4)) * 3.6 / 100.0
        val tripKm = u16BE(f, 8) / 1000.0
        val phaseA = abs(s16BE(f, 10)) / 100.0
        // The board's motion sensor (MPU6050) reports the temperature.
        val tempC = (s16BE(f, 12) / 340.0) + 36.53
        val battery = batteryFrom67Scale(raw67)

        val volts = trueVoltage
        val voltage = volts ?: raw67
        // Battery current: measured on newer boards; otherwise estimated from phase current x PWM.
        val current = batteryCurrent ?: if (pwmPercent >= 0) phaseA * pwmPercent / 100.0 else 0.0
        val cells = volts?.let { Battery.guessCells(it) } ?: 0
        data = tracker.apply(
            data, voltage = voltage, speedKmh = speed, currentA = current, temperatureC = tempC,
            batteryPercent = battery, loadPercent = pwmPercent,
        ).copy(
            tripKm = tripKm,
            voltageKnown = volts != null,
            voltageClass = if (cells > 0) Battery.voltageClass(cells) else 0,
            batteryGuessed = volts == null,
        )
    }

    /** Collects bytes into whole 24-byte frames (55 AA … 5A 5A 5A 5A). */
    private class FrameCollector {
        private val buf = ByteArray(24)
        private var size = 0
        private var collecting = false
        private var last = 0

        fun add(b: Byte): ByteArray? {
            val c = b.toInt() and 0xFF
            if (collecting) {
                buf[size++] = b
                if (size in 21..24 && c != 0x5A) { // footer must be 5A 5A 5A 5A
                    collecting = false
                    size = 0
                } else if (size == 24) {
                    collecting = false
                    size = 0
                    last = c
                    return buf.copyOf()
                }
            } else if (last == 0x55 && c == 0xAA) {
                buf[0] = 0x55
                buf[1] = 0xAA.toByte()
                size = 2
                collecting = true
            }
            last = c
            return null
        }
    }

    companion object {
        /** Battery % from the 67 V-scale voltage, WheelLog's default range (52.90–65.80 V). */
        fun batteryFrom67Scale(v: Double): Int {
            val raw = (v * 100).roundToInt()
            return when {
                raw <= 5290 -> 0
                raw >= 6580 -> 100
                else -> (raw - 5290) / 13
            }
        }
    }
}
