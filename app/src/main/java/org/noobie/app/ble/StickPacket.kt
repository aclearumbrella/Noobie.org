package org.noobie.app.ble

import java.util.UUID
import kotlin.math.roundToInt

/**
 * The "Noobie Stick" wrist display (M5Stack StickS3 running firmware/noobie-stick).
 *
 * Noobie is the only thing connected to the wheel; it passes what the rider needs to the
 * stick. The stick never talks to the wheel, so it can't change wheel settings either.
 *
 * Phone → stick: a 16-byte DATA packet, written 4 times a second.
 * Stick → phone: one-byte BUTTON notifications.
 *
 * The firmware (firmware/noobie-stick/src/main.cpp) must use the same layout.
 */
object StickPacket {

    val SERVICE: UUID = UUID.fromString("4e6f6f62-6965-5374-6963-6b0000000001")
    val DATA: UUID = UUID.fromString("4e6f6f62-6965-5374-6963-6b0000000002")
    val BUTTON: UUID = UUID.fromString("4e6f6f62-6965-5374-6963-6b0000000003")

    const val VERSION = 1
    const val SIZE = 16
    const val UNKNOWN = 255

    // Flag bits (byte 1)
    const val FLAG_METRIC = 1
    const val FLAG_WHEEL = 2        // wheel connected and data is fresh
    const val FLAG_RECORDING = 4    // a trip is being recorded
    const val FLAG_GPS_LOST = 8

    /** Button events the stick sends. */
    enum class Button(val code: Int) {
        A_SHORT(1), A_LONG(2), B_SHORT(3), B_LONG(4),
        /** Both buttons held 3 s: start the emergency countdown. */
        SOS(5),
        /** Any button during the countdown: stop it. */
        SOS_CANCEL(6);

        companion object {
            fun of(code: Int): Button? = entries.firstOrNull { it.code == code }
        }
    }

    /**
     * What the stick shows. Speeds and distances are already in the rider's units
     * (mph/miles or km/h/km); temperature in °F or °C.
     */
    data class Info(
        val metric: Boolean,
        val wheelLive: Boolean,
        val recording: Boolean = false,
        val gpsLost: Boolean = false,
        val speed: Double = 0.0,
        val batteryPercent: Int? = null,
        val loadPercent: Int? = null,
        val alarmPercent: Int = 80,
        val safeSpeed: Double? = null,
        val temperature: Double? = null,
        val tripDistance: Double = 0.0,
        val speedAlert: Double = 0.0,
        /** Emergency: 0 none, 1-10 seconds left, 200 sent, 201 cancelled, 202 failed. */
        val sos: Int = 0,
        /** Anti-theft guard: 0 off, 1 on, 2 alarm. */
        val guard: Int = 0,
    )

    /**
     * Byte layout (little-endian):
     *  0 version · 1 flags · 2-3 speed ×10 · 4 battery % · 5 load % · 6 power alarm %
     *  7-8 safe speed ×10 (0 = unknown) · 9-10 temperature (signed, whole degrees)
     *  11-12 trip distance ×10 · 13 speed alert (whole units) · 14 emergency state · 15 guard (0 off, 1 on, 2 alarm)
     * Unknown battery/load = 255. Temperature unknown = -32768.
     */
    fun encode(i: Info): ByteArray {
        val b = ByteArray(SIZE)
        b[0] = VERSION.toByte()
        var flags = 0
        if (i.metric) flags = flags or FLAG_METRIC
        if (i.wheelLive) flags = flags or FLAG_WHEEL
        if (i.recording) flags = flags or FLAG_RECORDING
        if (i.gpsLost) flags = flags or FLAG_GPS_LOST
        b[1] = flags.toByte()
        putU16(b, 2, tenths(i.speed))
        b[4] = (i.batteryPercent?.coerceIn(0, 100) ?: UNKNOWN).toByte()
        b[5] = (i.loadPercent?.takeIf { it >= 0 }?.coerceIn(0, 254) ?: UNKNOWN).toByte()
        b[6] = i.alarmPercent.coerceIn(1, 100).toByte()
        putU16(b, 7, i.safeSpeed?.let { tenths(it) } ?: 0)
        val t = i.temperature?.roundToInt()?.coerceIn(-32767, 32767) ?: -32768
        putU16(b, 9, t and 0xFFFF)
        putU16(b, 11, tenths(i.tripDistance))
        b[13] = i.speedAlert.roundToInt().coerceIn(0, 255).toByte()
        b[14] = i.sos.coerceIn(0, 255).toByte()
        b[15] = i.guard.coerceIn(0, 2).toByte()
        return b
    }

    /** Reads a packet back (the firmware does the same in C++; used by the tests). */
    fun decode(b: ByteArray): Info? {
        if (b.size < SIZE || b[0].toInt() != VERSION) return null
        val flags = b[1].toInt() and 0xFF
        fun u8(i: Int) = b[i].toInt() and 0xFF
        val temp = getU16(b, 9).let { if (it >= 0x8000) it - 0x10000 else it }
        return Info(
            metric = flags and FLAG_METRIC != 0,
            wheelLive = flags and FLAG_WHEEL != 0,
            recording = flags and FLAG_RECORDING != 0,
            gpsLost = flags and FLAG_GPS_LOST != 0,
            speed = getU16(b, 2) / 10.0,
            batteryPercent = u8(4).takeIf { it != UNKNOWN },
            loadPercent = u8(5).takeIf { it != UNKNOWN },
            alarmPercent = u8(6),
            safeSpeed = getU16(b, 7).takeIf { it > 0 }?.let { it / 10.0 },
            temperature = temp.takeIf { it != -32768 }?.toDouble(),
            tripDistance = getU16(b, 11) / 10.0,
            speedAlert = u8(13).toDouble(),
            sos = u8(14),
            guard = u8(15),
        )
    }

    /** Load colour on the stick: GREEN below alarm−20, YELLOW up to the alarm, RED at or over it. */
    enum class Band { GREEN, YELLOW, RED, UNKNOWN }

    fun band(loadPercent: Int?, alarmPercent: Int): Band = when {
        loadPercent == null || loadPercent < 0 -> Band.UNKNOWN
        loadPercent >= alarmPercent -> Band.RED
        loadPercent >= alarmPercent - YELLOW_WIDTH -> Band.YELLOW
        else -> Band.GREEN
    }

    /** How many load points below the alarm the yellow band starts. */
    const val YELLOW_WIDTH = 20

    private fun tenths(v: Double): Int = (v * 10).roundToInt().coerceIn(0, 65535)

    private fun putU16(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v shr 8) and 0xFF).toByte()
    }

    private fun getU16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
}
