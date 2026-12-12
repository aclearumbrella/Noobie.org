package org.noobie.app.trips

import java.util.Locale

/*
 * Maintenance diary (Dec 9, 2026): tire pressure, suspension air pressure and other work, per wheel,
 * with "check again every …" reminders. Kept on the phone in files/maintenance.csv. Noobie never
 * reads these from the wheel or sends anything to it: the rider types them in.
 *
 * Both of Sean's wheels have an air shock with two valves (top and bottom chambers):
 * the Inmotion V9 and the KingSong S18 Pro+.
 */

/** What kind of maintenance an entry is. */
enum class MaintKind(val label: String, val spoken: String) {
    TIRE("Tire pressure", "tire pressure"),
    SUSPENSION("Suspension air", "suspension air"),
    /** A quick look over the whole wheel (Dec 12, 2026: Sean found the S18's rear fender loose,
     * bending about 1/8" in toward the tire). */
    BODY("Body check", "a body check"),
    OTHER("General check", "a general check"),
}

/** One diary entry. Pressures are PSI; [odoKm] is the wheel's odometer when it was logged (if connected). */
data class MaintEntry(
    val timeMs: Long,
    val wheel: String,
    val kind: MaintKind,
    val tirePsi: Double? = null,
    /** Tire pressure FOUND before topping up (optional): shows slow leaks. */
    val foundPsi: Double? = null,
    val topPsi: Double? = null,
    val bottomPsi: Double? = null,
    val note: String = "",
    val odoKm: Double? = null,
)

/** "Check again every …". 0 turns that part off. */
data class MaintInterval(val days: Int = 0, val km: Double = 0.0) {
    val off: Boolean get() = days <= 0 && km <= 0.0
}

/** Something that needs checking on one wheel. [never] = nothing logged yet for it. */
data class MaintDue(
    val kind: MaintKind,
    val last: MaintEntry?,
    val daysSince: Int?,
    val kmSince: Double?,
) {
    val never: Boolean get() = last == null
}

object MaintFile {
    const val HEADER = "time_ms,wheel,kind,tire_psi,top_psi,bottom_psi,odo_km,note,found_psi"

    fun row(e: MaintEntry): String = listOf(
        e.timeMs.toString(),
        quote(e.wheel),
        e.kind.name,
        num(e.tirePsi),
        num(e.topPsi),
        num(e.bottomPsi),
        e.odoKm?.let { String.format(Locale.US, "%.3f", it) } ?: "",
        quote(e.note),
        num(e.foundPsi),
    ).joinToString(",")

    fun parse(lines: List<String>): List<MaintEntry> = lines.asSequence()
        .filter { it.isNotBlank() && !it.startsWith("time_ms") }
        .mapNotNull { line ->
            val c = split(line)
            if (c.size < 8) return@mapNotNull null
            try {
                MaintEntry(
                    timeMs = c[0].toLong(),
                    wheel = c[1],
                    kind = MaintKind.valueOf(c[2]),
                    tirePsi = c[3].toDoubleOrNull(),
                    topPsi = c[4].toDoubleOrNull(),
                    bottomPsi = c[5].toDoubleOrNull(),
                    odoKm = c[6].toDoubleOrNull(),
                    note = c[7],
                    foundPsi = c.getOrNull(8)?.toDoubleOrNull(), // added Dec 12, 2026; older rows have 8 columns
                )
            } catch (_: Exception) {
                null
            }
        }
        .sortedBy { it.timeMs }
        .toList()

    private fun num(v: Double?) = v?.let {
        if (it == Math.floor(it)) it.toLong().toString() else String.format(Locale.US, "%.1f", it)
    } ?: ""

    /** Notes can hold commas, quotes and line breaks: always quote text fields, CSV style. */
    private fun quote(s: String) = "\"" + s.replace("\r", "").replace("\n", " ").replace("\"", "\"\"") + "\""

    private fun split(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQ = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                inQ && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> inQ = !inQ
                ch == ',' && !inQ -> { out.add(sb.toString()); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }
}

object Maintenance {
    /** Starting reminders; the rider can change them. */
    val DEFAULTS: Map<MaintKind, MaintInterval> = mapOf(
        MaintKind.TIRE to MaintInterval(days = 14),
        MaintKind.SUSPENSION to MaintInterval(days = 30),
        MaintKind.BODY to MaintInterval(days = 7),
        MaintKind.OTHER to MaintInterval(km = 500 * 1.609344), // every 500 miles
    )

    private const val DAY_MS = 86_400_000L

    /** The newest entry of [kind] for [wheel]. */
    fun last(entries: List<MaintEntry>, wheel: String, kind: MaintKind): MaintEntry? =
        entries.filter { it.wheel == wheel && it.kind == kind }.maxByOrNull { it.timeMs }

    /**
     * Everything due on [wheel] now. [odoKm] is the wheel's odometer now (null if not connected),
     * for mileage reminders. Kinds whose reminder is off are never due. Kinds never logged are
     * listed as [MaintDue.never], so the screen can say "not logged yet".
     */
    fun due(
        entries: List<MaintEntry>,
        wheel: String,
        intervals: Map<MaintKind, MaintInterval>,
        nowMs: Long,
        odoKm: Double?,
    ): List<MaintDue> = MaintKind.entries.mapNotNull { kind ->
        val every = intervals[kind] ?: return@mapNotNull null
        if (every.off) return@mapNotNull null
        val last = last(entries, wheel, kind) ?: return@mapNotNull MaintDue(kind, null, null, null)
        val days = ((nowMs - last.timeMs) / DAY_MS).toInt()
        val km = if (odoKm != null && last.odoKm != null) (odoKm - last.odoKm).coerceAtLeast(0.0) else null
        val byDays = every.days > 0 && nowMs - last.timeMs >= every.days * DAY_MS
        val byKm = every.km > 0 && km != null && km >= every.km
        if (byDays || byKm) MaintDue(kind, last, days, km) else null
    }

    /** Pressure lost (PSI) that counts as a possible slow leak. */
    const val LEAK_PSI = 3.0

    /**
     * Possible slow leak: the newest tire entry on [wheel] FOUND the tire this many PSI below what
     * the entry before it SET it to. Null if there's no drop (or not enough entries to compare).
     * (Dec 12, 2026: slime came out of the S18's valve while checking the pressure.)
     */
    fun leak(entries: List<MaintEntry>, wheel: String): Leak? {
        val tires = entries.filter { it.wheel == wheel && it.kind == MaintKind.TIRE }.sortedBy { it.timeMs }
        if (tires.size < 2) return null
        val now = tires.last()
        val before = tires[tires.size - 2]
        val found = now.foundPsi ?: return null
        val set = before.tirePsi ?: return null
        val lost = set - found
        if (lost < LEAK_PSI) return null
        return Leak(lost, ((now.timeMs - before.timeMs) / DAY_MS).toInt().coerceAtLeast(0))
    }

    data class Leak(val psiLost: Double, val days: Int) {
        val text: String
            get() = String.format(
                Locale.US, "Tire lost %.0f PSI in %d %s. Check for a slow leak.",
                psiLost, days, if (days == 1) "day" else "days",
            )
    }

    /**
     * What Noobie says when you connect to a wheel that's overdue, or null if nothing is.
     * Only things logged before count: a brand-new diary doesn't nag.
     */
    fun spoken(due: List<MaintDue>): String? {
        val names = due.filter { !it.never }.map { it.kind.spoken }
        if (names.isEmpty()) return null
        val list = when (names.size) {
            1 -> names[0]
            2 -> names[0] + " and " + names[1]
            else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
        return "Maintenance due: $list."
    }
}
