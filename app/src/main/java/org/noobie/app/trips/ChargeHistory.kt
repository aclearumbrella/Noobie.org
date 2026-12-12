package org.noobie.app.trips

import java.util.Locale

/*
 * Charging history (Dec 12, 2026): every charge Noobie sees is saved (files/charges.csv), so the
 * charges can be counted and a charge that goes differently from this wheel's usual is flagged:
 *  - noticeably SLOWER than usual (a tired charger, a bad connection or a cold battery), or
 *  - finishing at a noticeably LOWER voltage than usual (the charger or the pack isn't reaching
 *    full any more).
 * Only charges Noobie watched count (wheel switched on and connected while charging).
 */

/** One charge, from when Noobie spotted it until the charger came off or the link ended. */
data class ChargeSession(
    val startMs: Long,
    val endMs: Long,
    val wheel: String,
    val startPct: Int,
    val endPct: Int,
    val startV: Double,
    val peakV: Double,
    /** When the battery first showed 80 % (null if it never did). */
    val reach80Ms: Long? = null,
    /** The voltage levelled off at 100 %: the charger was finishing. */
    val topped: Boolean = false,
) {
    val minutes: Int get() = ((endMs - startMs) / 60_000L).toInt()

    /**
     * Charging speed (points per hour) up to 80 %, where chargers charge at full speed; null if this
     * charge didn't cover enough of that stretch to measure (started above 70 %, or added < 10 points).
     */
    val rateTo80: Double?
        get() {
            if (startPct > 70) return null
            val toPct = minOf(endPct, 80)
            val toMs = if (endPct >= 80) reach80Ms ?: endMs else endMs
            val hours = (toMs - startMs) / 3_600_000.0
            if (toPct - startPct < 10 || hours <= 0) return null
            return (toPct - startPct) / hours
        }
}

object ChargeFile {
    const val HEADER = "start_ms,end_ms,wheel,start_pct,end_pct,start_v,peak_v,reach80_ms,topped"

    fun row(c: ChargeSession): String = listOf(
        c.startMs, c.endMs, "\"" + c.wheel.replace("\"", "") + "\"", c.startPct, c.endPct,
        String.format(Locale.US, "%.2f", c.startV), String.format(Locale.US, "%.2f", c.peakV),
        c.reach80Ms ?: "", if (c.topped) 1 else 0,
    ).joinToString(",")

    fun parse(lines: List<String>): List<ChargeSession> = lines.mapNotNull { line ->
        if (line.isBlank() || line.startsWith("start_ms")) return@mapNotNull null
        val c = line.split(",")
        if (c.size < 9) return@mapNotNull null
        try {
            ChargeSession(
                startMs = c[0].toLong(), endMs = c[1].toLong(), wheel = c[2].trim('"'),
                startPct = c[3].toInt(), endPct = c[4].toInt(),
                startV = c[5].toDouble(), peakV = c[6].toDouble(),
                reach80Ms = c[7].toLongOrNull(), topped = c[8] == "1",
            )
        } catch (_: Exception) {
            null
        }
    }.sortedBy { it.startMs }
}

object ChargeHistory {
    /** Shorter than this isn't worth saving (a test plug-in, a quick top-up). */
    const val MIN_MINUTES = 10
    /** Slower than this share of the wheel's usual speed is flagged. */
    const val SLOW_SHARE = 0.75
    /** Finishing this many volts below the usual is flagged. */
    const val LOW_PEAK_V = 0.4
    /** Earlier charges needed before anything is compared. */
    const val MIN_HISTORY = 2

    /** Plain-English flags for [c] compared with the same wheel's earlier charges in [earlier]. */
    fun flags(c: ChargeSession, earlier: List<ChargeSession>): List<String> {
        val mine = earlier.filter { it.wheel == c.wheel && it.startMs < c.startMs }
        val out = ArrayList<String>()
        val rate = c.rateTo80
        val usualRates = mine.mapNotNull { it.rateTo80 }
        if (rate != null && usualRates.size >= MIN_HISTORY) {
            val usual = median(usualRates)
            if (rate < usual * SLOW_SHARE) {
                out.add(String.format(Locale.US, "Charged slower than usual (%.0f %% an hour; usually %.0f).", rate, usual))
            }
        }
        val usualPeaks = mine.filter { it.topped }.map { it.peakV }
        if (c.topped && usualPeaks.size >= MIN_HISTORY) {
            val usual = median(usualPeaks)
            if (c.peakV < usual - LOW_PEAK_V) {
                out.add(String.format(Locale.US, "Finished at a lower voltage than usual (%.1f V; usually %.1f V).", c.peakV, usual))
            }
        }
        return out
    }

    private fun median(xs: List<Double>): Double {
        val s = xs.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
