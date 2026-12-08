package org.noobie.app.ui

import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.trips.TripFile
import org.noobie.app.trips.TripGroups
import org.noobie.app.trips.TripStats
import org.noobie.app.trips.TripPoint
import org.noobie.app.trips.TripRecorder
import org.noobie.app.trips.TripStore
import org.noobie.app.trips.TripSummary
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.Critical
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.wheel.Units
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saved trips. When trips come from more than one wheel, the screen first shows one card per
 * wheel; tap a wheel to see its trips. With only one wheel, the trips are listed straight away.
 * Tap a trip for its route and details.
 */
@Composable
fun TripsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val recorder by TripRecorder.state.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<TripStore.SavedTrip?>(null) }
    var chosenWheel by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val trips by produceState<List<TripStore.SavedTrip>?>(null, recorder.recording, refresh) {
        value = withContext(Dispatchers.IO) { TripStore.list(context) }
    }

    val open = selected
    if (open != null) {
        BackHandler { selected = null; refresh++ }
        TripDetail(
            open,
            onBack = { selected = null; refresh++ },
            onDeleted = { selected = null; refresh++ },
            modifier = modifier,
        )
        return
    }

    val list = trips
    val groups = remember(list) { TripGroups.byWheel(list ?: emptyList()) { it.wheel } }
    val menu = TripGroups.needsMenu(groups)
    // A wheel whose trips were all deleted or moved: fall back to the menu.
    val wheel = chosenWheel?.takeIf { w -> menu && groups.any { it.wheel == w } }
    if (wheel != null) BackHandler { chosenWheel = null }
    val shown = if (wheel != null) groups.first { it.wheel == wheel }.trips else list

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (wheel != null) wheelLabel(wheel) else "Trips",
                    color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (wheel != null) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { chosenWheel = null }) { Text("All wheels", color = TextMain) }
                }
            }
        }
        if (recorder.recording) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Label("RECORDING NOW")
                    Text(
                        distanceText(recorder.summary.distanceKm, LocalMetric.current) + " · " +
                            duration(recorder.summary.durationSec) + " · stop it on the Ride screen",
                        color = Accent, fontSize = 15.sp,
                    )
                }
            }
        }
        when {
            list == null || shown == null -> item { Text("Loading…", color = TextMuted) }
            list.isEmpty() -> item {
                Panel(Modifier.fillMaxWidth()) {
                    Label("NO TRIPS YET")
                    Text("Tap Start trip on the Ride screen. Your trips will show up here.", color = TextMuted, fontSize = 15.sp)
                }
            }
            menu && wheel == null -> {
                // Wheel menu: one card per wheel.
                item { Totals(list.map { it.summary }, "ALL WHEELS") }
                items(groups, key = { "wheel:" + it.wheel }) { g ->
                    WheelRow(g) { chosenWheel = g.wheel }
                }
            }
            else -> {
                item { Totals(shown.map { it.summary }, if (wheel != null) "THIS WHEEL" else "ALL TRIPS") }
                if (wheel == TripGroups.UNKNOWN) {
                    item {
                        Text(
                            "These trips were recorded before Noobie saved the wheel name. " +
                                "Open one and tap \"Which wheel was this?\" to sort it.",
                            color = TextMuted, fontSize = 14.sp,
                        )
                    }
                }
                items(shown, key = { it.file.name }) { trip ->
                    // Inside one wheel's list, the wheel name on each row would just repeat the title.
                    TripRow(trip, showWheel = wheel == null) { selected = trip }
                }
            }
        }
        if (!list.isNullOrEmpty() && wheel == null) {
            item {
                OutlinedButton(
                    onClick = { scope.launch(Dispatchers.IO) { TripStore.backupAll(context) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) { Text("Back up all trips", color = TextMain) }
                Text(
                    "Makes one zip file of every trip. Save it to Google Drive, email it to yourself, " +
                        "or copy it to a computer. Nothing is uploaded unless you choose to.",
                    color = TextMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun Totals(all: List<TripSummary>, title: String) {
    val m = LocalMetric.current
    val dist = Units.distance(all.sumOf { it.distanceKm }, m)
    val riding = all.sumOf { it.ridingSec }
    Panel(Modifier.fillMaxWidth()) {
        Label(title)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ValueWithUnit(fmt(dist, 1), Units.distanceUnit(m), 26.sp)
            ValueWithUnit("${all.size}", "trips", 26.sp)
            ValueWithUnit(duration(riding), "", 26.sp)
        }
        Text("Riding time counts only while moving", color = TextMuted, fontSize = 12.sp)
        // Personal statistics (all from trips on this phone)
        val st = remember(all) { TripStats.of(all, System.currentTimeMillis()) }
        val unit = Units.distanceUnit(m)
        Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatRow(
                "This month",
                "${fmt(Units.distance(st.thisMonthKm, m), 1)} $unit · ${st.thisMonthTrips} " +
                    (if (st.thisMonthTrips == 1) "trip" else "trips"),
            )
            StatRow("Longest ride", "${fmt(Units.distance(st.longestKm, m), 1)} $unit")
            StatRow("Top speed", speedText(st.topSpeedKmh, m))
            StatRow("Average riding speed", speedText(st.avgRidingSpeedKmh, m))
            st.highestLoad?.let { StatRow("Highest load", "$it %") }
            st.batteryPer10Km?.let { per10Km ->
                // Per 10 km, or per 10 miles (a mile is 1.609 km).
                val per10 = if (m) per10Km else per10Km * 1.609344
                StatRow("Battery use", "about ${fmt(per10, 0)} % per 10 $unit")
            }
            // Personal records
            launchSec(st.best0to20mphSec, st.best0to30kmhSec, m)?.let { StatRow("Best " + launchLabel(m), "%.1f s".format(it)) }
            if (st.longestRidingSec > 0) StatRow("Longest riding time", duration(st.longestRidingSec))
            st.whPerKm?.let { StatRow("Energy use", whPer(it, m)) }
            st.capacityRecentWh?.let { now ->
                val then = st.capacityEarlyWh
                StatRow(
                    "Battery size (estimate)",
                    "about ${now.roundToInt()} Wh" + (then?.let { " (first rides: ${it.roundToInt()})" } ?: ""),
                )
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, color = TextMuted, fontSize = 14.sp, modifier = Modifier.weight(0.5f).padding(end = 12.dp))
        Text(value, color = TextMain, fontSize = 14.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.5f))
    }
}

/** One wheel on the wheel menu: name, trip count, last ride, total distance. */
@Composable
private fun WheelRow(g: TripGroups.Group<TripStore.SavedTrip>, onClick: () -> Unit) {
    val m = LocalMetric.current
    val shape = RoundedCornerShape(16.dp)
    val newest = g.trips.first()
    val lastRide = newest.summary.startMs.takeIf { it > 0 } ?: newest.file.lastModified()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Card)
            .border(1.dp, Border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                wheelLabel(g.wheel),
                color = if (g.wheel == TripGroups.UNKNOWN) TextMuted else Accent,
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${g.trips.size} " + (if (g.trips.size == 1) "trip" else "trips"),
                color = TextMuted, fontSize = 13.sp,
            )
            Text("Last ride " + date(lastRide), color = TextMuted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        ValueWithUnit(fmt(Units.distance(g.trips.sumOf { it.summary.distanceKm }, m), 1), Units.distanceUnit(m), 22.sp)
    }
}

@Composable
private fun TripRow(trip: TripStore.SavedTrip, showWheel: Boolean, onClick: () -> Unit) {
    val s = trip.summary
    val m = LocalMetric.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Card)
            .border(1.dp, Border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(date(s.startMs.takeIf { it > 0 } ?: trip.file.lastModified()), color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            // Which wheel (trips recorded before Dec 3, 2026 only know if the rider picked it)
            if (showWheel && trip.wheel.isNotEmpty()) {
                Text(trip.wheel, color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                duration(s.durationSec) + " · top " + speedText(s.topSpeedKmh, m),
                color = TextMuted, fontSize = 13.sp,
            )
            val battery = batteryRange(s)
            if (battery.isNotEmpty() || !s.hasRoute) {
                Text(
                    listOf(battery, if (s.hasRoute) "" else "no route").filter { it.isNotEmpty() }.joinToString(" · "),
                    color = TextMuted, fontSize = 13.sp,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        ValueWithUnit(fmt(Units.distance(s.distanceKm, m), 2), Units.distanceUnit(m), 22.sp)
    }
}

@Composable
private fun TripDetail(trip: TripStore.SavedTrip, onBack: () -> Unit, onDeleted: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val file = trip.file
    var confirmDelete by remember { mutableStateOf(false) }
    var pickWheel by remember { mutableStateOf(false) }
    // For older trips: the wheel the rider picked (saved on the phone, the trip file is never changed).
    var pickedWheel by remember(file) { mutableStateOf(if (trip.wheelSetByRider) trip.wheel else "") }
    var confirmCalibration by remember { mutableStateOf(false) }
    var usedCalibration by remember(file) { mutableStateOf(false) }
    val settings by SettingsStore.settings.collectAsState()
    val points by produceState<List<TripPoint>>(emptyList(), file) {
        value = withContext(Dispatchers.IO) { TripStore.points(file) }
    }
    val s = remember(points) { TripFile.summarize(points) }
    val route = remember(points) { points.filter { it.goodFix && !it.parked }.map { it.lat!! to it.lon!! } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(date(s.startMs.takeIf { it > 0 } ?: file.lastModified()), color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = onBack) { Text("All trips", color = TextMain) }
            }
        }
        item {
            if (route.size >= 2) {
                val mapModifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .clip(RoundedCornerShape(20.dp))
                if (settings.streetMap) {
                    StreetMap(route, null, follow = false, modifier = mapModifier)
                } else {
                    RouteCanvas(route, null, mapModifier)
                }
            } else {
                Panel(Modifier.fillMaxWidth()) {
                    Label("NO GPS ROUTE")
                    Text("This trip was recorded without GPS.", color = TextMuted, fontSize = 14.sp)
                }
            }
        }
        item {
            val m = settings.metric
            val rows = listOf(
                "Wheel" to when {
                    s.wheelName.isNotEmpty() -> s.wheelName
                    pickedWheel.isNotEmpty() -> "$pickedWheel (picked by you)"
                    else -> "not recorded"
                },
                "Distance" to distanceText(s.distanceKm, m),
                "GPS distance" to distanceText(s.gpsDistanceKm, m),
                "Wheel distance" to distanceText(s.wheelDistanceKm, m),
                "Duration" to duration(s.durationSec),
                "Riding time" to duration(s.ridingSec),
                "Top speed" to speedText(s.topSpeedKmh, m),
                "Average riding speed" to speedText(s.avgRidingSpeedKmh, m),
                "Battery" to (if (s.batteryStart != null) "${s.batteryStart} % → ${s.batteryEnd} %" else "—"),
                "Highest load" to (s.maxLoad?.let { "$it %" } ?: "—"),
                "Highest temperature" to (s.maxTempC?.let { tempText(it, m) } ?: "—"),
                launchLabel(m) to (launchSec(s.best0to20mphSec, s.best0to30kmhSec, m)?.let { "%.1f s".format(it) } ?: "—"),
                "Energy used" to (s.energyWh?.let { "${it.roundToInt()} Wh" + (s.whPerKm?.let { w -> " · " + whPer(w, m) } ?: "") } ?: "—"),
                "Battery size (estimate)" to (s.capacityEstimateWh?.let { "about ${it.roundToInt()} Wh" } ?: "needs a ride using 15 %+"),
                // How the wheel's speedometer compared with GPS on this ride
                "Wheel speed vs GPS" to if (s.calibrationSeconds >= 60) {
                    speedErrorText(s.speedCalibration).removePrefix("wheel reads ") + " (${s.calibrationSeconds / 60} min GPS)"
                } else {
                    "not enough GPS"
                },
            )
            Panel(Modifier.fillMaxWidth()) {
                rows.forEach { (label, value) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Label and value each get their own space, so long values wrap instead of colliding.
                        Text(label, color = TextMuted, fontSize = 15.sp, modifier = Modifier.weight(0.45f).padding(end = 12.dp))
                        Text(
                            value, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End, modifier = Modifier.weight(0.55f),
                        )
                    }
                }
            }
        }
        // Older trips don't know their wheel: let the rider say which one it was.
        if (s.wheelName.isEmpty() && points.isNotEmpty()) {
            item {
                OutlinedButton(onClick = { pickWheel = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (pickedWheel.isEmpty()) "Which wheel was this?" else "Change wheel",
                        color = TextMain, textAlign = TextAlign.Center,
                    )
                }
            }
        }
        // Use this trip's GPS speed check for the connected wheel (helps trips recorded before wheel names were saved).
        val wheel = settings.wheelName
        val tripWheel = s.wheelName.ifEmpty { pickedWheel }
        if (s.calibrationSeconds >= 60 && wheel.isNotEmpty() && (tripWheel.isEmpty() || tripWheel == wheel)) {
            item {
                if (usedCalibration) {
                    Text(
                        "Speed check saved for $wheel. See Wheel tab → This wheel.",
                        color = Accent, fontSize = 14.sp,
                    )
                } else {
                    OutlinedButton(onClick = { confirmCalibration = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Use this speed check for $wheel", color = TextMain, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { TripStore.shareGpx(context, file) }, modifier = Modifier.weight(1f)) {
                    Text("Share GPX", color = TextMain)
                }
                OutlinedButton(onClick = { TripStore.shareCsv(context, file) }, modifier = Modifier.weight(1f)) {
                    Text("Share CSV", color = TextMain)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Delete trip", color = Critical)
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (confirmCalibration) {
        AlertDialog(
            onDismissRequest = { confirmCalibration = false },
            title = { Text("Was this ride on ${settings.wheelName}?") },
            text = {
                Text(
                    "On this ride the ${speedErrorText(s.speedCalibration)}. " +
                        "Only say yes if this trip was ridden on ${settings.wheelName}."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCalibration = false
                    SettingsStore.addSpeedCalibration(settings.wheelName, s.speedCalibration, s.calibrationSeconds)
                    usedCalibration = true
                }) { Text("Yes, use it") }
            },
            dismissButton = { TextButton(onClick = { confirmCalibration = false }) { Text("No") } },
        )
    }

    if (pickWheel) {
        val choices = remember { SettingsStore.knownWheels() }
        AlertDialog(
            onDismissRequest = { pickWheel = false },
            title = { Text("Which wheel was this?") },
            text = {
                Column {
                    if (choices.isEmpty()) {
                        Text("Connect a wheel once, then it will show up here.", color = TextMuted)
                    }
                    choices.forEach { name ->
                        TextButton(
                            onClick = {
                                SettingsStore.setTripWheel(file.name, name)
                                pickedWheel = name
                                pickWheel = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (if (name == pickedWheel) "✓ " else "") + name,
                                color = if (name == pickedWheel) Accent else TextMain,
                                fontSize = 16.sp, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (pickedWheel.isNotEmpty()) {
                    TextButton(onClick = {
                        SettingsStore.forgetTrip(file.name)
                        pickedWheel = ""
                        pickWheel = false
                    }) { Text("Not sure") }
                }
            },
            dismissButton = { TextButton(onClick = { pickWheel = false }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this trip?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    TripStore.delete(file)
                    onDeleted()
                }) { Text("Delete", color = Critical) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

internal fun duration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/** "0–20 mph" for miles, "0–30 km/h" for metric. */
private fun launchLabel(metric: Boolean) = if (metric) "0–30 km/h" else "0–20 mph"

private fun launchSec(mph20: Double?, kmh30: Double?, metric: Boolean): Double? = if (metric) kmh30 else mph20

/** Energy per mile or per km, e.g. "41 Wh/mi". */
private fun whPer(whPerKm: Double, metric: Boolean): String =
    if (metric) "${whPerKm.roundToInt()} Wh/km" else "${(whPerKm * 1.609344).roundToInt()} Wh/mi"

/** The name shown for a wheel; trips nobody sorted yet go under "Unknown wheel". */
private fun wheelLabel(name: String) = name.ifEmpty { "Unknown wheel" }

private fun date(ms: Long): String = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.US).format(Date(ms))

/** e.g. "Battery 96 → 55 %" */
private fun batteryRange(s: TripSummary): String {
    val a = s.batteryStart ?: return ""
    val b = s.batteryEnd ?: return ""
    return "Battery $a → $b %"
}

/** e.g. "wheel reads 9.7 % high" from real ÷ wheel = 0.912. */
internal fun speedErrorText(realOverWheel: Double): String {
    val pct = (1.0 / realOverWheel - 1.0) * 100.0
    return when {
        kotlin.math.abs(pct) < 0.5 -> "wheel reads right"
        pct > 0 -> "wheel reads ${fmt(pct, 1)} % high"
        else -> "wheel reads ${fmt(-pct, 1)} % low"
    }
}
