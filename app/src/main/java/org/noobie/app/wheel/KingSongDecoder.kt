package org.noobie.app.wheel

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Turns raw KingSong packets into WheelData.
 *
 * Packet layout (20 bytes): AA 55 | 14 data bytes | type (byte 16) | 14 5A 5A
 * Byte layout learned from WheelLog (GPL-3.0, github.com/Wheellog/Wheellog.Android)
 * and checked against a real KingSong S18 Pro+ on Dec 1, 2026.
 *
 * Types decoded:
 *   A9 live data: voltage, speed, total distance, current, temperature
 *   B9 trip distance, seconds counter, top speed, fan, charging, temperature 2
 *   BB name and firmware, e.g. "KS-S18-0205"
 *   F5 motor load
 *   F6 speed limit reported by the wheel
 *
 * Pure Kotlin (no Android), so it can be tested on any computer.
 */
class KingSongDecoder(
    bluetoothName: String = "",
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** Learns this wheel's load behaviour for Safe speed. Start from a saved or default model. */
    val model: LoadModel = LoadModel(),
) {
    var data = WheelData(wheelName = bluetoothName, connected = true, isReal = true)
        private set

    private var lastLiveMs = 0L
    private var haveLastLive = false
    private var movingSeconds = 0.0
    private var movingKm = 0.0
    private var steadyBattery = -1
    private var steadyVoltage = -1.0

    /** Decode one packet. Returns true if it was a KingSong packet we understand. */
    fun decode(p: ByteArray): Boolean {
        if (p.size < 20) return false
        if (p[0] != 0xAA.toByte() || p[1] != 0x55.toByte()) return false
        when (u8(p, 16)) {
            0xA9 -> live(p)
            0xB9 -> distanceAndFan(p)
            0xBB -> name(p)
            0xF5 -> data = data.copy(loadPercent = u8(p, 15))
            0xF6 -> data = data.copy(wheelSpeedLimitKmh = int2R(p, 2) / 100.0)
            else -> return false
        }
        return true
    }

    // ---------- packet types ----------

    private fun live(p: ByteArray) {
        val now = clock()
        val voltage = int2R(p, 2) / 100.0
        val speed = abs(int2R(p, 4)) / 100.0
        val totalKm = int4R(p, 6) / 1000.0
        val current = ((p[10].toInt() and 0xFF) or (p[11].toInt() shl 8)) / 100.0
        val tempC = int2R(p, 12) / 100.0

        // Our own moving average (only counts time when moving faster than 1 km/h).
        if (haveLastLive) {
            val dt = min((now - lastLiveMs) / 1000.0, 2.0)
            if (speed > 1.0 && dt > 0) {
                movingSeconds += dt
                movingKm += speed * dt / 3600.0
            }
        }
        lastLiveMs = now
        haveLastLive = true

        val (voltClass, guessed) = voltageClass(voltage)
        val livePct = batteryPercent(voltage, voltClass)
        // Voltage sags under load, which makes battery % dip while accelerating.
        // Only trust it when current is low (stopped, coasting); otherwise keep the last steady value.
        if (steadyBattery < 0 || abs(current) < STEADY_CURRENT_A) {
            steadyBattery = livePct
            steadyVoltage = voltage
        }
        model.update(speed, current, voltage, data.loadPercent)
        data = data.copy(
            voltage = voltage,
            speedKmh = speed,
            totalKm = totalKm,
            currentA = current,
            temperatureC = tempC,
            topSpeedKmh = max(data.topSpeedKmh, speed),
            avgSpeedKmh = if (movingSeconds > 0) movingKm / (movingSeconds / 3600.0) else 0.0,
            batteryPercent = steadyBattery,
            batteryUnderLoadPercent = livePct,
            modelReady = model.ready,
            loadK = model.k,
            loadR = model.r,
            sagVPerA = model.sag,
            modelSamples = model.samples,
            restVoltage = steadyVoltage,
            voltageClass = voltClass,
            batteryGuessed = guessed,
            updatedAtMs = now,
        )
    }

    private fun distanceAndFan(p: ByteArray) {
        data = data.copy(
            tripKm = int4R(p, 2) / 1000.0,
            wheelSeconds = int2R(p, 6) and 0xFFFF,
            topSpeedKmh = max(data.topSpeedKmh, int2R(p, 8) / 100.0),
            fanOn = p[12].toInt() != 0,
            charging = p[13].toInt() != 0,
            temperature2C = int2R(p, 14) / 100.0,
        )
    }

    private fun name(p: ByteArray) {
        var end = 2
        while (end < 16 && p[end].toInt() != 0) end++
        val full = String(p, 2, end - 2, Charsets.US_ASCII).trim()
        val parts = full.split("-")
        val model = if (parts.size > 1) parts.dropLast(1).joinToString("-") else full
        val firmware = parts.lastOrNull()?.toIntOrNull()?.let { String.format(java.util.Locale.US, "%.2f", it / 100.0) } ?: ""
        data = data.copy(model = model, firmware = firmware)
    }

    // ---------- battery ----------

    /**
     * Which pack voltage this wheel has. From the model/Bluetooth name when we know it
     * (lists from WheelLog), otherwise guessed from the voltage (marked as guessed).
     */
    private fun voltageClass(voltage: Double): Pair<Int, Boolean> {
        val id = (data.model + " " + data.wheelName).uppercase(java.util.Locale.US)
        val known = when {
            listOf("F22P").any { it in id } -> 176
            listOf("F18P").any { it in id } -> 151
            listOf("S20", "S22").any { it in id } -> 126
            listOf("S19").any { it in id } -> 100
            listOf("18L", "16X", "S18", "S16", "RW", "ROCKW").any { it in id } -> 84
            else -> 0
        }
        if (known != 0) return known to false
        val guess = when {
            voltage <= 68.0 -> 67
            voltage <= 85.0 -> 84
            voltage <= 101.0 -> 100
            voltage <= 127.0 -> 126
            voltage <= 152.0 -> 151
            else -> 176
        }
        return guess to true
    }

    companion object {
        /** Battery % is only updated when the current is below this (amps). */
        const val STEADY_CURRENT_A = 2.0

        /** Linear battery %, same ranges WheelLog uses by default. */
        fun batteryPercent(voltage: Double, voltClass: Int): Int {
            val (empty, full) = when (voltClass) {
                176 -> 131.25 to 173.25
                151 -> 112.5 to 148.5
                126 -> 93.75 to 123.75
                100 -> 75.0 to 99.0
                84 -> 62.5 to 82.5
                else -> 50.0 to 66.0 // 67.2 V wheels
            }
            val pct = (voltage - empty) / (full - empty) * 100.0
            return pct.toInt().coerceIn(0, 100)
        }

        // ---------- byte helpers ----------
        // KingSong sends numbers low byte first, in 2-byte words.

        fun u8(p: ByteArray, i: Int): Int = p[i].toInt() and 0xFF

        /** Signed 16-bit number from bytes i (low) and i+1 (high). */
        fun int2R(p: ByteArray, i: Int): Int =
            ((u8(p, i + 1) shl 8) or u8(p, i)).toShort().toInt()

        /** 32-bit number from two little-endian words, high word first. */
        fun int4R(p: ByteArray, i: Int): Long =
            ((u8(p, i + 1).toLong() shl 24) or (u8(p, i).toLong() shl 16) or
                (u8(p, i + 3).toLong() shl 8) or u8(p, i + 2).toLong())

        fun hex(text: String): ByteArray =
            text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
