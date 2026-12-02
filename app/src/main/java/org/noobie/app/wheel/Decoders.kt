package org.noobie.app.wheel

import java.util.Locale

/** Picks the right decoder for a connected wheel. */
object Decoders {

    /** Which Bluetooth data channel the wheel uses. */
    enum class Channel {
        /** FFE0/FFE1: KingSong, Begode/Gotway, Veteran/Leaperkim */
        FFE1,
        /** Nordic UART (6e400001…): Inmotion V9/V11–V14 (also Ninebot Z, not supported yet) */
        NORDIC_UART,
        /** Anything else (older Inmotion V5/V8/V10, Ninebot…): not supported yet */
        OTHER,
    }

    /**
     * Returns a decoder, or null if Noobie can't read this wheel yet.
     * [model] is the Safe speed model saved for this wheel (or a fresh one).
     */
    fun create(channel: Channel, bluetoothName: String, model: LoadModel): WheelDecoder? {
        val name = bluetoothName.uppercase(Locale.US)
        return when (channel) {
            Channel.FFE1 ->
                if (isKingSongName(name)) KingSongDecoder(bluetoothName, model = model)
                else SniffingDecoder(bluetoothName, model)
            Channel.NORDIC_UART ->
                if (isInmotionV2Name(name)) InmotionV2Decoder(bluetoothName, model = model) else null
            Channel.OTHER -> null
        }
    }

    /** KingSong names start "KS" (e.g. KSN-S18Pro+…); Rockwheel uses the KingSong format too. */
    fun isKingSongName(upper: String): Boolean =
        upper.startsWith("KS") || upper.startsWith("KINGSONG") || upper.startsWith("ROCKW") || upper == "RW"

    /** Inmotion V9, V11, V11Y, V12, V12S, V13, V14 names start like "V9-", "V12-", "V13PRO-". */
    fun isInmotionV2Name(upper: String): Boolean =
        Regex("^V(9|1[1-4])").containsMatchIn(upper) || upper.startsWith("INMOTION V")
}

/**
 * For wheels on the FFE1 channel whose name doesn't say KingSong: Begode, Veteran (and others).
 * Watches the incoming bytes and locks onto whichever format they match. Sends nothing.
 */
class SniffingDecoder(
    bluetoothName: String,
    override val model: LoadModel,
    clock: () -> Long = { System.currentTimeMillis() },
) : WheelDecoder {
    private val candidates: List<WheelDecoder> = listOf(
        GotwayDecoder(bluetoothName, clock, model),
        VeteranDecoder(bluetoothName, clock, model),
        KingSongDecoder(bluetoothName, clock, model),
    )
    private var chosen: WheelDecoder? = null
    private val blank = WheelData(wheelName = bluetoothName, connected = true, isReal = true)

    override val brand: String get() = chosen?.brand ?: ""
    override val data: WheelData get() = chosen?.data ?: blank

    override fun decode(p: ByteArray): Boolean {
        chosen?.let { return it.decode(p) }
        for (c in candidates) {
            if (c.decode(p)) {
                chosen = c
                return true
            }
        }
        return false
    }
}
