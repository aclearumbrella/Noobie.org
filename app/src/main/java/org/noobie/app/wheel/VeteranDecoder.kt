package org.noobie.app.wheel

import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.roundToInt
import org.noobie.app.wheel.Bytes.s16BE
import org.noobie.app.wheel.Bytes.u16BE
import org.noobie.app.wheel.Bytes.u32RevBE

/**
 * Veteran / Leaperkim wheels (Sherman, Abrams, Patton, Lynx, Oryx…) and Nosfet.
 *
 * Frames start DC 5A 5C, then a length byte, then the data (numbers big end first).
 * Newer firmware adds a CRC32 check at the end, which is verified. Frames can be split across
 * Bluetooth notifications. Veteran wheels stream on their own: Noobie sends nothing to them.
 *
 * Layout from WheelLog (GPL-3.0), checked with WheelLog's recorded packets.
 */
class VeteranDecoder(
    bluetoothName: String = "",
    private val clock: () -> Long = { System.currentTimeMillis() },
    override val model: LoadModel = LoadModel(),
) : WheelDecoder {
    override val brand = "Veteran"
    override var data = WheelData(wheelName = bluetoothName, connected = true, isReal = true, brand = "Veteran")
        private set

    private val tracker = LiveTracker(clock, model)
    private val frames = FrameCollector()
    private var lastByteMs = 0L

    override fun decode(p: ByteArray): Boolean {
        val now = clock()
        // A gap means a packet was lost: start looking for a fresh frame.
        if (now - lastByteMs > 100) frames.reset()
        lastByteMs = now
        var live = false
        for (b in p) {
            val f = frames.add(b) ?: continue
            liveFrame(f)
            live = true
        }
        return live
    }

    private fun liveFrame(f: ByteArray) {
        val voltage = u16BE(f, 4) / 100.0
        val speed = abs(s16BE(f, 6)) / 10.0
        val tripKm = u32RevBE(f, 8) / 1000.0
        val totalKm = u32RevBE(f, 12) / 1000.0
        val phaseA = abs(s16BE(f, 16)) / 10.0
        val tempC = s16BE(f, 18) / 100.0
        val charging = u16BE(f, 22) != 0
        val ver = u16BE(f, 28)
        val gen = ver / 1000
        // Real PWM from Abrams (gen 2) onward; older Shermans don't send it.
        val pwm = if (gen >= 2) (u16BE(f, 34) / 100.0) else -1.0
        // Battery current isn't sent; estimate it from phase current x PWM, as WheelLog does.
        val current = if (pwm >= 0) phaseA * pwm / 100.0 else 0.0
        val cells = cellsFor(gen)
        data = tracker.apply(
            data, voltage = voltage, speedKmh = speed, currentA = current, temperatureC = tempC,
            batteryPercent = batteryPercent(voltage, gen), loadPercent = if (pwm >= 0) pwm.roundToInt() else -1,
            totalKm = totalKm,
            minPlausibleVoltage = cellsFor(gen) * 2.8,
        ).copy(
            tripKm = tripKm,
            charging = charging,
            model = modelName(gen),
            firmware = String.format(Locale.US, "%03d.%01d.%02d", ver / 1000, (ver % 1000) / 100, ver % 100),
            voltageClass = Battery.voltageClass(cells),
            batteryGuessed = false,
        )
    }

    /** Collects bytes into whole frames: DC 5A 5C | length | data, with CRC32 on newer firmware. */
    private class FrameCollector {
        private var buf = java.io.ByteArrayOutputStream()
        private var old1 = 0
        private var old2 = 0
        private var len = 0
        private var state = 0 // 0 = searching, 1 = reading length, 2 = collecting
        private var usingCrc = false

        fun reset() {
            old1 = 0
            old2 = 0
            state = 0
        }

        fun add(b: Byte): ByteArray? {
            val c = b.toInt() and 0xFF
            when (state) {
                2 -> {
                    val size = buf.size()
                    // Fixed bytes that must be 0 (sanity checks, as WheelLog does)
                    if ((size == 22 && c != 0x00) || (size == 30 && !(c == 0x00 || c == 0x07)) ||
                        (size == 23 && (c and 0xFE) != 0x00)
                    ) {
                        reset()
                        return null
                    }
                    buf.write(c)
                    if (size == len + 3) {
                        reset()
                        val frame = buf.toByteArray()
                        if (len > 38 || usingCrc) {
                            val crc = CRC32()
                            crc.update(frame, 0, len)
                            val provided = ((frame[len].toLong() and 0xFF) shl 24) or
                                ((frame[len + 1].toLong() and 0xFF) shl 16) or
                                ((frame[len + 2].toLong() and 0xFF) shl 8) or
                                (frame[len + 3].toLong() and 0xFF)
                            if (crc.value != provided) return null
                            usingCrc = true
                        }
                        return frame
                    }
                }
                1 -> {
                    buf.write(c)
                    len = c
                    state = 2
                    old2 = old1
                    old1 = c
                }
                else -> {
                    if (c == 0x5C && old1 == 0x5A && old2 == 0xDC) {
                        buf = java.io.ByteArrayOutputStream()
                        buf.write(0xDC)
                        buf.write(0x5A)
                        buf.write(0x5C)
                        state = 1
                    } else if (c == 0x5A && old1 == 0xDC) {
                        old2 = old1
                    } else {
                        old2 = 0
                    }
                    old1 = c
                }
            }
            return null
        }
    }

    companion object {
        fun modelName(gen: Int): String = when (gen) {
            0, 1 -> "Sherman"
            2 -> "Abrams"
            3 -> "Sherman S"
            4 -> "Patton"
            5 -> "Lynx"
            6 -> "Sherman L"
            7 -> "Patton S"
            8 -> "Oryx"
            9 -> "Lynx S"
            42 -> "Nosfet Apex"
            43 -> "Nosfet Aero"
            44 -> "Nosfet Aeon"
            else -> "Veteran"
        }

        fun cellsFor(gen: Int): Int = when (gen) {
            4, 7, 43 -> 30
            8 -> 42
            in 0..3 -> 24
            else -> 36
        }

        /** WheelLog's default battery ranges for each Veteran model family. */
        fun batteryPercent(voltage: Double, gen: Int): Int {
            val v = (voltage * 100).roundToInt()
            val (empty, full, step) = when (gen) {
                in 0..3 -> Triple(7935, 9870, 19.5)
                4, 7, 43 -> Triple(9918, 12337, 24.2)
                5, 6, 9, 42, 44 -> Triple(11902, 14805, 29.03)
                8 -> Triple(13886, 17272, 34.125)
                else -> return Battery.percent(voltage, Battery.guessCells(voltage))
            }
            return when {
                v <= empty -> 0
                v >= full -> 100
                else -> ((v - empty) / step).roundToInt()
            }
        }
    }
}
