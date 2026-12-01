package org.noobie.app.ble

/**
 * The ONLY bytes Noobie.org is allowed to send to a KingSong wheel.
 *
 * Safety rule: Noobie never changes a wheel setting. It may only send
 * information requests on this allow-list. Every outgoing packet is checked
 * with isAllowed() right before sending; anything else is blocked and logged.
 *
 * KingSong request layout (20 bytes, same as WheelLog):
 *   AA 55 | 14 zero bytes | type | 14 | 5A 5A
 */
object KingSongRequests {

    /** 0x9B = "tell me your name/model". Newer KingSong wheels start sending live data after this. */
    private const val TYPE_NAME = 0x9B

    private val ALLOWED_TYPES = setOf(TYPE_NAME)

    fun nameRequest(): ByteArray = request(TYPE_NAME)

    private fun request(type: Int): ByteArray = byteArrayOf(
        0xAA.toByte(), 0x55,
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        type.toByte(), 0x14, 0x5A, 0x5A,
    )

    /** True only for an exact, unmodified allow-listed request. */
    fun isAllowed(bytes: ByteArray): Boolean {
        if (bytes.size != 20) return false
        if (bytes[0] != 0xAA.toByte() || bytes[1] != 0x55.toByte()) return false
        for (i in 2..15) if (bytes[i] != 0.toByte()) return false
        if ((bytes[16].toInt() and 0xFF) !in ALLOWED_TYPES) return false
        return bytes[17] == 0x14.toByte() && bytes[18] == 0x5A.toByte() && bytes[19] == 0x5A.toByte()
    }
}
