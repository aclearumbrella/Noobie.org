package org.noobie.app.alerts

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** The words of Noobie's emergency text and voice lines (kept apart so they can be tested). */
object SosText {

    /** Seconds the rider has to cancel before Noobie texts and calls. */
    const val COUNTDOWN_SECONDS = 10

    data class Where(val lat: Double, val lon: Double, val accuracyM: Double?, val ageSec: Long)

    /**
     * Example:
     * "NOOBIE SOS: I may need help. I pressed the emergency button on my unicycle app.
     *  Location: https://maps.google.com/?q=42.48088,-88.07947 (within 4 m, 12 s ago, 11:42 AM).
     *  Wheel: KSN-S18Pro+--5909, 0 mph, battery 56%. I'll be calling you now."
     */
    fun message(
        where: Where?,
        wheelName: String?,
        speedText: String?,
        battery: Int?,
        nowMs: Long,
        zone: TimeZone = TimeZone.getDefault(),
    ): String {
        val time = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = zone }.format(Date(nowMs))
        val sb = StringBuilder("NOOBIE SOS: I may need help. I pressed the emergency button on my unicycle app.")
        if (where != null) {
            sb.append(" Location: https://maps.google.com/?q=")
                .append(String.format(Locale.US, "%.5f,%.5f", where.lat, where.lon))
            val details = mutableListOf<String>()
            where.accuracyM?.let { details.add("within ${it.roundToInt()} m") }
            details.add(if (where.ageSec < 60) "${where.ageSec} s ago" else "${where.ageSec / 60} min ago")
            details.add(time)
            sb.append(" (").append(details.joinToString(", ")).append(").")
        } else {
            sb.append(" Location unknown (no GPS fix), sent at $time.")
        }
        val wheel = listOfNotNull(
            wheelName?.takeIf { it.isNotBlank() },
            speedText,
            battery?.let { "battery $it%" },
        )
        if (wheel.isNotEmpty()) sb.append(" Wheel: ").append(wheel.joinToString(", ")).append(".")
        sb.append(" I'll be calling you now.")
        return sb.toString()
    }

    fun test(contactName: String): String =
        "Noobie test: this is how an emergency text from my unicycle app will look if I press the SOS button. " +
            "No need to do anything${if (contactName.isNotBlank()) ", $contactName" else ""}."

    fun countdownStart(contactName: String): String =
        "Emergency. Texting and calling ${contactName.ifBlank { "your contact" }} in $COUNTDOWN_SECONDS seconds. " +
            "Press any button to cancel."

    /** Only the digits and a leading +, so "(847) 555-0100" becomes "8475550100". */
    fun cleanNumber(raw: String): String {
        val t = raw.trim()
        val digits = t.filter { it.isDigit() }
        return if (t.startsWith("+")) "+$digits" else digits
    }

    fun looksLikeNumber(raw: String): Boolean = cleanNumber(raw).count { it.isDigit() } in 7..15
}
