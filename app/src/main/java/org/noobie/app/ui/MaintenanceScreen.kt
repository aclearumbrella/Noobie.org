package org.noobie.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.ble.WheelLink
import org.noobie.app.trips.ChargeHistory
import org.noobie.app.trips.ChargeHistoryStore
import org.noobie.app.trips.ChargeSession
import org.noobie.app.trips.MaintDue
import org.noobie.app.trips.MaintEntry
import org.noobie.app.trips.MaintInterval
import org.noobie.app.trips.MaintKind
import org.noobie.app.trips.Maintenance
import org.noobie.app.trips.MaintenanceStore
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Critical
import org.noobie.app.ui.theme.OnAccent
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.ui.theme.Warning
import org.noobie.app.wheel.ChargeEstimator
import org.noobie.app.wheel.Units
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Maintenance diary (opened from the Wheel tab): log tire and suspension pressures and other work
 * per wheel, see what's due, and set how often to check. Typed in by the rider; nothing is read
 * from or sent to the wheel.
 */
@Composable
fun MaintenanceScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    remember { MaintenanceStore.load(context); ChargeHistoryStore.load(context) }
    val entries by MaintenanceStore.entries.collectAsState()
    val intervals by MaintenanceStore.intervals.collectAsState()
    val settings by SettingsStore.settings.collectAsState()
    val live by WheelLink.wheelData.collectAsState()
    val charges by ChargeHistoryStore.sessions.collectAsState()
    val metric = settings.metric

    val wheels = remember(entries) {
        (SettingsStore.knownWheels() + entries.map { it.wheel } + listOfNotNull(live?.wheelName))
            .filter { it.isNotEmpty() }.distinct().sorted()
    }
    var wheel by remember {
        mutableStateOf(live?.wheelName?.takeIf { it.isNotEmpty() } ?: settings.wheelName.ifEmpty { wheels.firstOrNull() ?: "" })
    }
    // The odometer is only known for the wheel that's connected right now.
    val odoKm = live?.takeIf { it.wheelName == wheel && it.totalKm > 0 }?.totalKm
    val now = System.currentTimeMillis()
    val due = remember(entries, intervals, wheel, odoKm) { Maintenance.due(entries, wheel, intervals, now, odoKm) }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onBack, contentPadding = ChoicePadding) { Text("← Wheel", color = TextMain) }
                Spacer(Modifier.width(12.dp))
                Text("Maintenance", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (wheels.isEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("Connect to your wheel once, then its diary shows up here.", color = TextMain, fontSize = 16.sp)
                }
            }
            return@LazyColumn
        }

        // ---- Which wheel ----
        if (wheels.size > 1) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    wheels.forEach { w -> Choice(w, w == wheel) { wheel = w } }
                }
            }
        }

        // ---- What's due ----
        item {
            val myCharges = charges.filter { it.wheel == wheel }
            val lastFlags = myCharges.lastOrNull()?.let { c -> ChargeHistory.flags(c, myCharges) } ?: emptyList()
            DuePanel(wheel, due, intervals, metric, Maintenance.leak(entries, wheel), lastFlags)
        }

        // ---- Log something ----
        item { LogPanel(wheel, entries, odoKm, metric) }

        // ---- Reminders ----
        item { RemindersPanel(intervals, metric) }

        // ---- Charging history ----
        item { ChargeHistoryPanel(charges.filter { it.wheel == wheel }) }

        // ---- History ----
        val mine = entries.filter { it.wheel == wheel }.sortedByDescending { it.timeMs }
        item { Label("DIARY · ${mine.size} ENTRIES") }
        items(mine, key = { "${it.timeMs}|${it.kind}" }) { e -> EntryRow(e, metric) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick, contentPadding = ChoicePadding,
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
        ) { Text(text) }
    } else {
        OutlinedButton(onClick = onClick, contentPadding = ChoicePadding) { Text(text, color = TextMain) }
    }
}

@Composable
private fun DuePanel(
    wheel: String,
    due: List<MaintDue>,
    intervals: Map<MaintKind, MaintInterval>,
    metric: Boolean,
    leak: Maintenance.Leak?,
    chargeFlags: List<String>,
) {
    Panel(Modifier.fillMaxWidth()) {
        Label("DUE · $wheel")
        Spacer(Modifier.height(4.dp))
        leak?.let { Text(it.text, color = Critical, fontSize = 16.sp) }
        chargeFlags.forEach { Text("Last charge: $it", color = Warning, fontSize = 15.sp) }
        val overdue = due.filter { !it.never }
        val never = due.filter { it.never }
        if (overdue.isEmpty() && never.isEmpty() && leak == null && chargeFlags.isEmpty()) {
            Text("All caught up.", color = Accent, fontSize = 16.sp)
        }
        overdue.forEach { d ->
            val since = listOfNotNull(
                d.daysSince?.let { "$it days" },
                d.kmSince?.let { distanceText(it, metric, 0) },
            ).joinToString(" · ")
            Text("${d.kind.label}: due ($since since last)", color = Warning, fontSize = 16.sp)
        }
        never.forEach { d ->
            Text("${d.kind.label}: not logged yet", color = TextMuted, fontSize = 14.sp)
        }
        Text(
            "Noobie says what's due once when you connect to this wheel (not while riding). " +
                "Reminders: " + MaintKind.entries.joinToString(" · ") { k ->
                    "${k.label.lowercase()} ${everyText(intervals[k] ?: MaintInterval(), metric)}"
                },
            color = TextMuted, fontSize = 12.sp,
        )
    }
}

@Composable
private fun LogPanel(wheel: String, entries: List<MaintEntry>, odoKm: Double?, metric: Boolean) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MaintKind.TIRE) }
    var tire by remember { mutableStateOf("") }
    var found by remember { mutableStateOf("") }
    var top by remember { mutableStateOf("") }
    var bottom by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val last = Maintenance.last(entries, wheel, kind)

    Panel(Modifier.fillMaxWidth()) {
        Label("LOG MAINTENANCE")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MaintKind.entries.forEach { k -> Choice(k.label, k == kind) { kind = k; message = "" } }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (last == null) "Last: nothing logged yet" else "Last: ${values(last)} · ${ago(last.timeMs)}",
            color = TextMuted, fontSize = 13.sp,
        )
        Spacer(Modifier.height(6.dp))
        when (kind) {
            MaintKind.TIRE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PsiField("Found (optional)", found, Modifier.weight(1f)) { found = it }
                PsiField("Set to (PSI)", tire, Modifier.weight(1f)) { tire = it }
            }
            MaintKind.SUSPENSION -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PsiField("Top chamber (PSI)", top, Modifier.weight(1f)) { top = it }
                PsiField("Bottom chamber (PSI)", bottom, Modifier.weight(1f)) { bottom = it }
            }
            MaintKind.BODY -> Text(
                "Look over: shell and frame, mudguard and fender (nothing loose or rubbing), pedals and " +
                    "bolts, tire tread and sidewall, valve (no slime), charge port. Nothing wrong? Just tap Save.",
                color = TextMuted, fontSize = 13.sp,
            )
            MaintKind.OTHER -> {}
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = note, onValueChange = { note = it },
            label = {
                Text(
                    when (kind) {
                        MaintKind.OTHER -> "What did you do?"
                        MaintKind.BODY -> "Anything found? (optional)"
                        else -> "Note (optional)"
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            if (odoKm != null) "Odometer now: ${distanceText(odoKm, metric, 0)} (saved with the entry)"
            else "Connect to this wheel to save the odometer too (needed for mileage reminders).",
            color = TextMuted, fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    val t = tire.toPsi()
                    val f = found.toPsi()
                    val a = top.toPsi()
                    val b = bottom.toPsi()
                    val ok = when (kind) {
                        MaintKind.TIRE -> t != null
                        MaintKind.SUSPENSION -> a != null || b != null
                        MaintKind.BODY -> true
                        MaintKind.OTHER -> note.isNotBlank()
                    }
                    if (!ok) {
                        message = when (kind) {
                            MaintKind.TIRE -> "Enter the tire pressure (1–400 PSI)."
                            MaintKind.SUSPENSION -> "Enter at least one chamber pressure (1–400 PSI)."
                            MaintKind.BODY -> ""
                            MaintKind.OTHER -> "Write what you did."
                        }
                    } else {
                        MaintenanceStore.add(
                            context,
                            MaintEntry(
                                timeMs = System.currentTimeMillis(), wheel = wheel, kind = kind,
                                tirePsi = if (kind == MaintKind.TIRE) t else null,
                                foundPsi = if (kind == MaintKind.TIRE) f else null,
                                topPsi = if (kind == MaintKind.SUSPENSION) a else null,
                                bottomPsi = if (kind == MaintKind.SUSPENSION) b else null,
                                note = note.trim(), odoKm = odoKm,
                            ),
                        )
                        tire = ""; found = ""; top = ""; bottom = ""; note = ""
                        message = Maintenance.leak(MaintenanceStore.entries.value, wheel)
                            ?.takeIf { kind == MaintKind.TIRE }?.text ?: "Saved."
                    }
                },
                contentPadding = ChoicePadding,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
            ) { Text("Save") }
            Spacer(Modifier.width(12.dp))
            if (message.isNotEmpty()) {
                Text(message, color = if (message == "Saved.") Accent else Critical, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun PsiField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' }.take(5)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
private fun RemindersPanel(intervals: Map<MaintKind, MaintInterval>, metric: Boolean) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("REMINDERS")
                Text("How often to check. Leave a box empty for no reminder.", color = TextMuted, fontSize = 12.sp)
            }
            OutlinedButton(onClick = { open = !open }, contentPadding = ChoicePadding) {
                Text(if (open) "Done" else "Change", color = TextMain)
            }
        }
        if (open) {
            val unit = if (metric) "km" else "miles"
            MaintKind.entries.forEach { k ->
                val every = intervals[k] ?: MaintInterval()
                var days by remember(k, every) { mutableStateOf(if (every.days > 0) every.days.toString() else "") }
                var dist by remember(k, every) {
                    mutableStateOf(if (every.km > 0) fmt(Units.distance(every.km, metric), 0) else "")
                }
                Spacer(Modifier.height(8.dp))
                Text(k.label, color = TextMain, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = days, onValueChange = { v -> days = v.filter { it.isDigit() }.take(4) },
                        label = { Text("Every … days") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = dist, onValueChange = { v -> dist = v.filter { it.isDigit() }.take(5) },
                        label = { Text("Every … $unit") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            val d = days.toIntOrNull() ?: 0
                            val km = (dist.toDoubleOrNull() ?: 0.0).let { if (metric) it else it / Units.MILES_PER_KM }
                            MaintenanceStore.setInterval(context, k, MaintInterval(d, km))
                        },
                        contentPadding = ChoicePadding,
                    ) { Text("Set", color = TextMain) }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(e: MaintEntry, metric: Boolean) {
    val context = LocalContext.current
    var confirm by remember(e) { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth(), radius = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${e.kind.label} · ${values(e)}", color = TextMain, fontSize = 15.sp)
                val odo = e.odoKm?.let { " · " + distanceText(it, metric, 0) } ?: ""
                Text(DATE.format(Date(e.timeMs)) + odo, color = TextMuted, fontSize = 12.sp)
                if (e.note.isNotEmpty() && e.kind != MaintKind.OTHER && e.kind != MaintKind.BODY) {
                    Text(e.note, color = TextMuted, fontSize = 13.sp)
                }
            }
            OutlinedButton(
                onClick = { if (confirm) MaintenanceStore.delete(context, e) else confirm = true },
                contentPadding = ChoicePadding,
            ) { Text(if (confirm) "Tap to delete" else "Delete", color = if (confirm) Critical else TextMain) }
        }
    }
}

/** Every charge Noobie watched on this wheel, newest first, with anything unusual flagged. */
@Composable
private fun ChargeHistoryPanel(charges: List<ChargeSession>) {
    var showAll by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        Label("CHARGING HISTORY · ${charges.size} CHARGES")
        if (charges.isEmpty()) {
            Text(
                "Charges show up here when the wheel is switched on and connected to Noobie while it charges.",
                color = TextMuted, fontSize = 13.sp,
            )
        }
        val newest = charges.sortedByDescending { it.startMs }
        (if (showAll) newest else newest.take(5)).forEach { c ->
            Spacer(Modifier.height(6.dp))
            val rate = c.rateTo80?.let { " · +${it.toInt()} %/h" } ?: ""
            Text(
                "${DATE.format(Date(c.startMs))}: ${c.startPct} → ${c.endPct} % in ${ChargeEstimator.duration(c.minutes)}$rate",
                color = TextMain, fontSize = 14.sp,
            )
            val extra = String.format(Locale.US, "Peak %.1f V", c.peakV) + if (c.topped) " · reached full" else ""
            Text(extra, color = TextMuted, fontSize = 12.sp)
            ChargeHistory.flags(c, charges).forEach { Text(it, color = Warning, fontSize = 13.sp) }
        }
        if (newest.size > 5) {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { showAll = !showAll }, contentPadding = ChoicePadding) {
                Text(if (showAll) "Show fewer" else "Show all ${newest.size}", color = TextMain)
            }
        }
    }
}

private val DATE = SimpleDateFormat("MMM d, yyyy", Locale.US)

private fun String.toPsi(): Double? = toDoubleOrNull()?.takeIf { it > 0 && it <= 400 }

private fun psi(v: Double) = if (v == Math.floor(v)) "${v.toLong()} PSI" else "${fmt(v, 1)} PSI"

/** "32 PSI", "Top 150 PSI / bottom 100 PSI", or the note. */
private fun values(e: MaintEntry): String = when (e.kind) {
    MaintKind.TIRE -> listOfNotNull(e.foundPsi?.let { "found " + psi(it) }, e.tirePsi?.let { "set " + psi(it) })
        .joinToString(" → ").replaceFirstChar { it.uppercase() }.ifEmpty { "—" }
    MaintKind.BODY -> e.note.ifEmpty { "All good" }
    MaintKind.SUSPENSION -> listOfNotNull(e.topPsi?.let { "top " + psi(it) }, e.bottomPsi?.let { "bottom " + psi(it) })
        .joinToString(" / ").replaceFirstChar { it.uppercase() }.ifEmpty { "—" }
    MaintKind.OTHER -> e.note.ifEmpty { "—" }
}

private fun ago(ms: Long): String {
    val days = ((System.currentTimeMillis() - ms) / 86_400_000L).toInt()
    return when (days) {
        0 -> "today"
        1 -> "yesterday"
        else -> "$days days ago"
    }
}

private fun everyText(i: MaintInterval, metric: Boolean): String {
    if (i.off) return "off"
    return "every " + listOfNotNull(
        i.days.takeIf { it > 0 }?.let { "$it days" },
        i.km.takeIf { it > 0 }?.let { distanceText(it, metric, 0) },
    ).joinToString(" or ")
}
