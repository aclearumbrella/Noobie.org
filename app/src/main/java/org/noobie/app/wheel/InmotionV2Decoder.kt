package org.noobie.app.wheel

import kotlin.math.abs
import kotlin.math.roundToInt
import org.noobie.app.wheel.Bytes.s16LE
import org.noobie.app.wheel.Bytes.u16LE
import org.noobie.app.wheel.Bytes.u32LE
import org.noobie.app.wheel.Bytes.u32RevLE
import org.noobie.app.wheel.Bytes.u8

/**
 * Inmotion's newer wheels: V9, V11, V11Y, V12 (HS/HT/Pro), V12S, V13 (and Pro), V14.
 *
 * These wheels only send live data when asked, so Noobie asks a few times a second
 * (see InmotionV2Requests: four read-only questions, nothing else).
 *
 * Messages: AA AA | flags | length | command | data | check byte (XOR of everything).
 * Any AA or A5 inside the message is sent with an A5 in front ("escaped").
 * Numbers are little end first. Each model family puts the live numbers in different places.
 *
 * Layout from WheelLog (GPL-3.0), checked with WheelLog's recorded packets from real wheels.
 */
class InmotionV2Decoder(
    bluetoothName: String = "",
    clock: () -> Long = { System.currentTimeMillis() },
    override val model: LoadModel = LoadModel(),
) : WheelDecoder {
    override val brand = "Inmotion"
    override var data = WheelData(wheelName = bluetoothName, connected = true, isReal = true, brand = "Inmotion")
        private set

    /** Which Inmotion model, from the wheel's "car type" answer. */
    enum class Model(val id: Int, val label: String, val cells: Int, val layout: Layout) {
        V11(61, "Inmotion V11", 20, Layout.V11),
        V11Y(62, "Inmotion V11Y", 20, Layout.V13),
        V12HS(71, "Inmotion V12 HS", 24, Layout.V12),
        V12HT(72, "Inmotion V12 HT", 24, Layout.V12),
        V12PRO(73, "Inmotion V12 Pro", 24, Layout.V12),
        V13(81, "Inmotion V13", 30, Layout.V13),
        V13PRO(82, "Inmotion V13 Pro", 30, Layout.V13),
        V14G(91, "Inmotion V14 50GB", 32, Layout.V13),
        V14S(92, "Inmotion V14 50S", 32, Layout.V13),
        V12S(111, "Inmotion V12S", 20, Layout.V13),
        V9(121, "Inmotion V9", 20, Layout.V13),
    }

    /** Where the live numbers sit. V11 has an older and a newer (main board 1.4+) layout. */
    enum class Layout { V11, V12, V13 }

    var wheelModel: Model? = null
        private set
    /** V11 only: true = main board firmware 1.4 or newer (different layout). Null = not known yet. */
    var v11New: Boolean? = null
        private set

    private val tracker = LiveTracker(clock, model)
    private val collector = Collector()

    // ---------------- decoding ----------------

    override fun decode(p: ByteArray): Boolean {
        var live = false
        for (b in p) {
            val msg = collector.add(b) ?: continue
            if (handle(msg)) live = true
        }
        return live
    }

    /** One whole, checked message: [flags, length, command, data...]. */
    private fun handle(m: ByteArray): Boolean {
        val flags = u8(m, 0)
        val len = u8(m, 1)
        val command = u8(m, 2) and 0x7F
        if (len < 1 || m.size < len + 2) return false
        val d = m.copyOfRange(3, len + 2)
        when {
            flags == FLAG_INITIAL && command == CMD_MAIN_INFO -> mainInfo(d, len)
            flags == FLAG_DEFAULT && command == CMD_TOTAL_STATS -> totals(d)
            flags == FLAG_DEFAULT && command == CMD_REALTIME -> return realtime(d)
        }
        return false
    }

    private fun mainInfo(d: ByteArray, len: Int) {
        if (d.isEmpty()) return
        when (u8(d, 0)) {
            0x01 -> if (len >= 6) { // car type
                val series = d[2].toInt()
                val type = d[3].toInt()
                val m = Model.entries.firstOrNull { it.id == series * 10 + type }
                if (m != null) {
                    wheelModel = m
                    data = data.copy(model = m.label, voltageClass = Battery.voltageClass(m.cells))
                } else {
                    data = data.copy(model = "Inmotion (unknown model ${series * 10 + type})")
                }
            }
            0x06 -> if (len >= 24) { // firmware versions
                val main1 = d[14].toInt()
                val main2 = d[13].toInt()
                val main3 = u16LE(d, 11)
                val drv = "${d[5].toInt()}.${d[4].toInt()}.${u16LE(d, 2)}"
                val ble = "${d[23].toInt()}.${d[22].toInt()}.${u16LE(d, 20)}"
                data = data.copy(firmware = "Main $main1.$main2.$main3 · Drv $drv · BLE $ble")
                v11New = !(main1 < 2 && main2 < 4)
            }
        }
    }

    private fun totals(d: ByteArray) {
        if (d.size < 20) return
        // Total distance in units of 10 m
        data = data.copy(totalKm = u32LE(d, 0) * 10 / 1000.0)
    }

    private fun realtime(d: ByteArray): Boolean {
        val m = wheelModel ?: return false // can't read live numbers until we know the model
        val r = when (m.layout) {
            Layout.V11 -> if (v11New == true) v11New(d) else v11Old(d)
            Layout.V12 -> v12(d)
            Layout.V13 -> v13(d)
        } ?: return false
        data = tracker.apply(
            data, voltage = r.voltage, speedKmh = r.speedKmh, currentA = r.currentA,
            temperatureC = r.tempC, batteryPercent = r.battery, loadPercent = r.pwm.coerceIn(0, 100),
            minPlausibleVoltage = m.cells * MIN_CELL_VOLTS,
        ).copy(
            voltageKnown = r.voltage >= m.cells * MIN_CELL_VOLTS,
            tripKm = r.tripKm,
            temperature2C = r.temp2C,
            wheelSpeedLimitKmh = r.speedLimitKmh,
            charging = r.charging,
            voltageClass = Battery.voltageClass(m.cells),
            batteryGuessed = false,
        )
        return true
    }

    private class Live(
        val voltage: Double,
        val currentA: Double,
        val speedKmh: Double,
        val pwm: Int,
        val battery: Int,
        val tempC: Double,
        val temp2C: Double,
        val tripKm: Double,
        val speedLimitKmh: Double,
        val charging: Boolean,
    )

    /** Inmotion sends temperatures as one byte offset by 80 (and wrapped). */
    private fun temp(d: ByteArray, i: Int): Double = (u8(d, i) + 80 - 256).toDouble()

    private fun v11Old(d: ByteArray): Live? {
        if (d.size < 38) return null
        val stateAt = if (d.size < 49) 36 else 38
        return Live(
            voltage = u16LE(d, 0) / 100.0,
            currentA = s16LE(d, 2) / 100.0,
            speedKmh = abs(s16LE(d, 4)) / 100.0,
            pwm = (u16LE(d, 36) / 100.0).roundToInt(),
            battery = u8(d, 16) and 0x7F,
            tempC = temp(d, 17),
            temp2C = temp(d, 20),
            tripKm = u16LE(d, 12) * 10 / 1000.0,
            speedLimitKmh = u16LE(d, 28) / 100.0,
            charging = d.size > stateAt && (u8(d, stateAt) shr 7) and 1 == 1,
        )
    }

    private fun v11New(d: ByteArray): Live? {
        if (d.size < 58) return null
        return Live(
            voltage = u16LE(d, 0) / 100.0,
            currentA = s16LE(d, 2) / 100.0,
            speedKmh = abs(s16LE(d, 4)) / 100.0,
            pwm = (abs(s16LE(d, 8)) / 100.0).roundToInt(),
            battery = (u16LE(d, 28) / 100.0).roundToInt(),
            tempC = temp(d, 42),
            temp2C = temp(d, 45),
            tripKm = u16LE(d, 26) * 10 / 1000.0,
            speedLimitKmh = u16LE(d, 34) / 100.0,
            charging = (u8(d, 56) shr 7) and 1 == 1,
        )
    }

    private fun v12(d: ByteArray): Live? {
        if (d.size < 55) return null
        return Live(
            voltage = u16LE(d, 0) / 100.0,
            currentA = s16LE(d, 2) / 100.0,
            speedKmh = abs(s16LE(d, 4)) / 100.0,
            pwm = (abs(s16LE(d, 8)) / 100.0).roundToInt(),
            battery = (u16LE(d, 24) / 100.0).roundToInt(),
            tempC = temp(d, 40),
            temp2C = temp(d, 41),
            tripKm = u16LE(d, 22) * 10 / 1000.0,
            speedLimitKmh = u16LE(d, 30) / 100.0,
            charging = (u8(d, 54) shr 7) and 1 == 1,
        )
    }

    /** V13 layout, also used by V9, V11Y, V12S and V14. */
    private fun v13(d: ByteArray): Live? {
        if (d.size < 75) return null
        // V13 keeps its trip in a 32-bit number (metres); the others in 16 bits (units of 10 m).
        val tripKm = if (wheelModel == Model.V13 || wheelModel == Model.V13PRO) {
            u32RevLE(d, 10) / 1000.0
        } else {
            u16LE(d, 28) * 10 / 1000.0
        }
        return Live(
            voltage = u16LE(d, 0) / 100.0,
            currentA = s16LE(d, 2) / 100.0,
            speedKmh = abs(s16LE(d, 8)) / 100.0,
            pwm = (abs(s16LE(d, 14)) / 100.0).roundToInt(),
            battery = ((u16LE(d, 34) + u16LE(d, 36)) / 200.0).roundToInt(),
            tempC = temp(d, 58),
            temp2C = temp(d, 59),
            tripKm = tripKm,
            speedLimitKmh = u16LE(d, 40) / 100.0,
            charging = (u8(d, 74) shr 7) and 1 == 1,
        )
    }

    // ---------------- asking for data (read-only) ----------------

    private var lastAskMs = 0L
    private var asks = 0

    /**
     * What to ask next, every ~200 ms: the model first (until it answers), then (V11 only) the
     * firmware version, then live data, with the total distance every 5th time.
     */
    override fun nextRequest(nowMs: Long): ByteArray? {
        if (nowMs - lastAskMs < ASK_EVERY_MS) return null
        lastAskMs = nowMs
        asks++
        return when {
            wheelModel == null -> InmotionV2Requests.carType()
            wheelModel == Model.V11 && v11New == null -> InmotionV2Requests.versions()
            asks % 5 == 0 -> InmotionV2Requests.totalStats()
            else -> InmotionV2Requests.realTime()
        }
    }

    /** Collects bytes into whole messages, removing the A5 escapes and checking the XOR byte. */
    private class Collector {
        private val buf = java.io.ByteArrayOutputStream()
        private var state = 0 // 0 search, 1 flags, 2 length, 3 collecting
        private var escaped = false
        private var prevAA = false
        private var len = 0

        /** Returns [flags, length, command, data...] for a good message, else null. */
        fun add(b: Byte): ByteArray? {
            val c = b.toInt() and 0xFF
            if (c == 0xA5 && !escaped) { // escape marker: the next byte is plain data
                escaped = true
                prevAA = false
                return null
            }
            val wasEscaped = escaped
            escaped = false
            when (state) {
                3 -> {
                    buf.write(c)
                    if (buf.size() == len + 5) { // AA AA flags len + (len bytes) + check
                        state = 0
                        prevAA = false
                        val whole = buf.toByteArray()
                        val body = whole.copyOfRange(0, whole.size - 1)
                        var x = 0
                        for (v in body) x = x xor (v.toInt() and 0xFF)
                        return if (x == (whole.last().toInt() and 0xFF)) body.copyOfRange(2, body.size) else null
                    }
                }
                2 -> { buf.write(c); len = c; state = 3 }
                1 -> { buf.write(c); state = 2 }
                else -> {
                    // A new message starts with AA AA (never escaped).
                    if (c == 0xAA && !wasEscaped && prevAA) {
                        buf.reset()
                        buf.write(0xAA)
                        buf.write(0xAA)
                        state = 1
                        prevAA = false
                    } else {
                        prevAA = c == 0xAA && !wasEscaped
                    }
                }
            }
            return null
        }
    }

    companion object {
        const val FLAG_INITIAL = 0x11
        const val FLAG_DEFAULT = 0x14
        const val CMD_MAIN_INFO = 0x02
        const val CMD_REALTIME = 0x04
        const val CMD_TOTAL_STATS = 0x11
        const val ASK_EVERY_MS = 200L
        /** Below 2.8 V per cell a reading can't be real (the wheel would have shut down long before). */
        const val MIN_CELL_VOLTS = 2.8
    }
}

/**
 * The only four messages Noobie ever sends to an Inmotion wheel. All are questions
 * ("what model are you", "what firmware", "send live data", "send total distance");
 * none changes anything on the wheel.
 */
object InmotionV2Requests {
    fun carType(): ByteArray = build(InmotionV2Decoder.FLAG_INITIAL, InmotionV2Decoder.CMD_MAIN_INFO, byteArrayOf(0x01))
    fun versions(): ByteArray = build(InmotionV2Decoder.FLAG_INITIAL, InmotionV2Decoder.CMD_MAIN_INFO, byteArrayOf(0x06))
    fun realTime(): ByteArray = build(InmotionV2Decoder.FLAG_DEFAULT, InmotionV2Decoder.CMD_REALTIME, ByteArray(0))
    fun totalStats(): ByteArray = build(InmotionV2Decoder.FLAG_DEFAULT, InmotionV2Decoder.CMD_TOTAL_STATS, ByteArray(0))

    /** Every allowed message, exactly as sent. */
    val all: List<ByteArray> get() = listOf(carType(), versions(), realTime(), totalStats())

    private fun build(flags: Int, command: Int, payload: ByteArray): ByteArray {
        val body = byteArrayOf(flags.toByte(), (payload.size + 1).toByte(), command.toByte()) + payload
        var check = 0
        for (b in body) check = check xor (b.toInt() and 0xFF)
        val out = java.io.ByteArrayOutputStream()
        out.write(0xAA)
        out.write(0xAA)
        for (b in body) {
            val v = b.toInt() and 0xFF
            if (v == 0xAA || v == 0xA5) out.write(0xA5)
            out.write(v)
        }
        out.write(check)
        return out.toByteArray()
    }
}
