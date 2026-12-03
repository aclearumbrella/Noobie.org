package org.noobie.app.wheel

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One wheel brand's data format. Each brand has its own decoder:
 * KingSong, Begode/Gotway, Veteran/Leaperkim, Inmotion (V9, V11–V14).
 *
 * Decoders are pure Kotlin (no Android), so they are tested on any computer
 * with real packets recorded from real wheels (from WheelLog's tests).
 *
 * Safety rule: a decoder may ask for information (nextRequest), never change a setting.
 * Every request also passes ReadOnlyRequests.isAllowed() in WheelLink before it is sent.
 */
interface WheelDecoder {
    /** e.g. "KingSong", "Begode", "Veteran", "Inmotion". Empty until the brand is known. */
    val brand: String

    /** Latest decoded numbers. */
    val data: WheelData

    /** Learns this wheel's load behaviour for Safe speed. */
    val model: LoadModel

    /** Decode one Bluetooth notification. Returns true when the live numbers changed. */
    fun decode(p: ByteArray): Boolean

    /**
     * A read-only information request to send now, or null. Called about 10 times a second.
     * Only wheels that need asking (Inmotion) return anything here.
     */
    fun nextRequest(nowMs: Long): ByteArray? = null
}

/**
 * The bookkeeping every brand shares: top and average speed, the steady battery %
 * (ignores voltage sag), feeding the Safe speed model, and the time stamp.
 */
class LiveTracker(
    private val clock: () -> Long,
    val model: LoadModel,
) {
    private var lastLiveMs = 0L
    private var haveLastLive = false
    private var lastBatteryMs = 0L
    private var haveLastLiveForBattery = false
    private var movingSeconds = 0.0
    private var movingKm = 0.0
    private var steadyBattery = -1
    private var steadyVoltage = -1.0
    /** Smoothed battery % while riding (follows the trusted readings over about half a minute). */
    private var smoothBattery = -1.0

    /**
     * Apply one live reading. [batteryPercent] is what the wheel or voltage says right now
     * (it dips under load); the screen shows the steady value.
     * [loadPercent] -1 = this wheel doesn't report load.
     */
    fun apply(
        d: WheelData,
        voltage: Double,
        speedKmh: Double,
        currentA: Double,
        temperatureC: Double,
        batteryPercent: Int,
        loadPercent: Int,
        totalKm: Double = d.totalKm,
        /** Readings below this voltage can't be real for this pack (0 = no check). */
        minPlausibleVoltage: Double = 0.0,
    ): WheelData {
        val now = clock()
        val speed = abs(speedKmh)
        if (voltage < minPlausibleVoltage) {
            // e.g. a V9 once reported 37 V on a 20-cell (about 75 V) pack while parked.
            // Don't let an impossible voltage reach the battery %, Safe speed or the limit.
            return d.copy(
                speedKmh = speed,
                currentA = currentA,
                temperatureC = temperatureC,
                topSpeedKmh = max(d.topSpeedKmh, speed),
                voltageKnown = false,
                updatedAtMs = now,
            )
        }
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

        // Battery % the rider sees. Voltage sags under load (battery seems lower) and rises when
        // braking (regen, battery seems higher), so a raw reading bounces 3–4 points while riding.
        //  - Only readings with little current are trusted (not pulling hard, not braking).
        //  - Stopped: a trusted reading is shown as it is (the voltage is at rest).
        //  - Riding: trusted readings are smoothed over about 30 s, and the number can only go DOWN.
        //    It can go back up after you stop (e.g. it recovered, or you're charging).
        val trusted = currentA < STEADY_CURRENT_A && currentA > -REGEN_IGNORE_A
        // Time since the last TRUSTED reading: only 1 reading in 6 or so is trusted while riding, so
        // counting every reading made the 30 s smoothing act like 3 minutes (seen Dec 3, 2026: the
        // screen ran 5-10 points high, then dropped 9 points at once when stopping).
        val dt = if (haveLastLiveForBattery) min((now - lastBatteryMs) / 1000.0, SMOOTH_SECONDS) else 0.0
        if (trusted) {
            lastBatteryMs = now
            haveLastLiveForBattery = true
        }
        when {
            steadyBattery < 0 -> {
                steadyBattery = batteryPercent
                smoothBattery = batteryPercent.toDouble()
                steadyVoltage = voltage
            }
            !trusted -> Unit // keep the last steady value
            speed < STOPPED_KMH -> {
                steadyBattery = batteryPercent
                smoothBattery = batteryPercent.toDouble()
                steadyVoltage = voltage
            }
            else -> {
                smoothBattery += (batteryPercent - smoothBattery) * (dt / (SMOOTH_SECONDS + dt))
                steadyBattery = min(steadyBattery, smoothBattery.roundToInt())
                steadyVoltage = voltage
            }
        }
        model.update(speed, currentA, voltage, loadPercent)
        return d.copy(
            voltage = voltage,
            voltageKnown = true,
            speedKmh = speed,
            totalKm = totalKm,
            currentA = currentA,
            temperatureC = temperatureC,
            topSpeedKmh = max(d.topSpeedKmh, speed),
            avgSpeedKmh = if (movingSeconds > 0) movingKm / (movingSeconds / 3600.0) else 0.0,
            batteryPercent = steadyBattery,
            batteryUnderLoadPercent = batteryPercent,
            loadPercent = loadPercent,
            modelReady = model.ready,
            loadK = model.k,
            loadR = model.r,
            sagVPerA = model.sag,
            modelSamples = model.samples,
            restVoltage = steadyVoltage,
            updatedAtMs = now,
        )
    }

    companion object {
        /** Battery % is only updated when the current is below this (amps). */
        const val STEADY_CURRENT_A = 2.0
        /** Braking (regen) above this many amps pushes voltage up: not trusted for battery %. */
        const val REGEN_IGNORE_A = 0.5
        /** Below this speed (km/h) the wheel counts as stopped. */
        const val STOPPED_KMH = 1.0
        /** While riding, battery % follows trusted readings over about this many seconds. */
        const val SMOOTH_SECONDS = 30.0
    }
}

/** Battery helpers shared by the brands. */
object Battery {
    /**
     * Linear battery % from pack voltage and cell count: 3.125 V per cell = 0 %, 4.125 V = 100 %.
     * Same as WheelLog's default ranges for KingSong (e.g. 62.5–82.5 V for 20 cells).
     */
    fun percent(voltage: Double, cells: Int): Int {
        if (cells <= 0) return -1
        val perCell = voltage / cells
        return ((perCell - 3.125) / 1.0 * 100.0).toInt().coerceIn(0, 100)
    }

    /** Nominal "class" voltage for a cell count, e.g. 20 cells = 84 V. */
    fun voltageClass(cells: Int): Int = when (cells) {
        16 -> 67
        20 -> 84
        24 -> 100
        28 -> 117
        30 -> 126
        32 -> 134
        36 -> 151
        40 -> 168
        42 -> 176
        else -> (cells * 4.2).toInt()
    }

    /** Best guess of cell count from a full-ish pack voltage (used only when the model is unknown). */
    fun guessCells(voltage: Double): Int = when {
        voltage <= 68.0 -> 16
        voltage <= 85.0 -> 20
        voltage <= 101.0 -> 24
        voltage <= 118.0 -> 28
        voltage <= 127.0 -> 30
        voltage <= 135.0 -> 32
        voltage <= 152.0 -> 36
        voltage <= 169.0 -> 40
        else -> 42
    }
}

/** Reading numbers out of packets. Brands differ in byte order. */
object Bytes {
    fun u8(p: ByteArray, i: Int): Int = p[i].toInt() and 0xFF

    /** Unsigned 16-bit, big end first. */
    fun u16BE(p: ByteArray, i: Int): Int = (u8(p, i) shl 8) or u8(p, i + 1)

    /** Signed 16-bit, big end first. */
    fun s16BE(p: ByteArray, i: Int): Int = u16BE(p, i).toShort().toInt()

    /** Unsigned 16-bit, little end first. */
    fun u16LE(p: ByteArray, i: Int): Int = (u8(p, i + 1) shl 8) or u8(p, i)

    /** Signed 16-bit, little end first. */
    fun s16LE(p: ByteArray, i: Int): Int = u16LE(p, i).toShort().toInt()

    /** Signed 32-bit, big end first. */
    fun s32BE(p: ByteArray, i: Int): Long =
        ((u8(p, i) shl 24) or (u8(p, i + 1) shl 16) or (u8(p, i + 2) shl 8) or u8(p, i + 3)).toLong()

    /** Unsigned 32-bit, little end first. */
    fun u32LE(p: ByteArray, i: Int): Long =
        ((u8(p, i + 3).toLong() shl 24) or (u8(p, i + 2).toLong() shl 16) or
            (u8(p, i + 1).toLong() shl 8) or u8(p, i).toLong())

    /** 32-bit made of two big-endian words, low word first (Veteran distances). */
    fun u32RevBE(p: ByteArray, i: Int): Long =
        ((u8(p, i + 2).toLong() shl 24) or (u8(p, i + 3).toLong() shl 16) or
            (u8(p, i).toLong() shl 8) or u8(p, i + 1).toLong())

    /** 32-bit made of two little-endian words, high word first (Inmotion V13 trip). */
    fun u32RevLE(p: ByteArray, i: Int): Long =
        ((u8(p, i + 1).toLong() shl 24) or (u8(p, i).toLong() shl 16) or
            (u8(p, i + 3).toLong() shl 8) or u8(p, i + 2).toLong())

    fun hex(text: String): ByteArray = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
