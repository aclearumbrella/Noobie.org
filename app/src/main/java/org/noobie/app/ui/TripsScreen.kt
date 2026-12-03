package org.noobie.app.ui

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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.trips.TripFile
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** List of saved trips; tap one for its route and details. */
@Composable
fun TripsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val recorder by TripRecorder.state.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<File?>(null) }

    val trips by produceState<List<TripStore.SavedTrip>?>(null, recorder.recording, refresh) {
        value = withContext(Dispatchers.IO) { TripStore.list(context) }
    }

    val open = selected
    if (open != null) {
        BackHandler { selected = null }
        TripDetail(open, onBack = { selected = null }, onDeleted = { selected = null; refresh++ }, modifier = modifier)
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Trips", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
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
        val list = trips
        when {
            list == null -> item { Text("Loading…", color = TextMuted) }
            list.isEmpty() -> item {
                Panel(Modifier.fillMaxWidth()) {
                    Label("NO TRIPS YET")
                    Text("Tap Start trip on the Ride screen. Your trips will show up here.", color = TextMuted, fontSize = 15.sp)
                }
            }
            else -> {
                item { Totals(list.map { it.summary }) }
                items(list, key = { it.file.name }) { trip ->
                    TripRow(trip) { selected = trip.file }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun Totals(all: List<TripSummary>) {
    val m = LocalMetric.current
    val dist = Units.distance(all.sumOf { it.distanceKm }, m)
    val riding = all.sumOf { it.ridingSec }
    Panel(Modifier.fillMaxWidth()) {
        Label("ALL TRIPS")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ValueWithUnit(fmt(dist, 1), Units.distanceUnit(m), 26.sp)
            ValueWithUnit("${all.size}", "trips", 26.sp)
            ValueWithUnit(duration(riding), "", 26.sp)
        }
        Text("Riding time counts only while moving", color = TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun TripRow(trip: TripStore.SavedTrip, onClick: () -> Unit) {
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
            // Which wheel (trips recorded before Dec 3, 2026 don't know)
            if (s.wheelName.isNotEmpty()) {
                Text(s.wheelName, color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
private fun TripDetail(file: File, onBack: () -> Unit, onDeleted: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmCalibration by remember { mutableStateOf(false) }
    var usedCalibration by remember(file) { mutableStateOf(false) }
    val settings by SettingsStore.settings.collectAsState()
    val points by produceState<List<TripPoint>>(emptyList(), file) {
        value = withContext(Dispatchers.IO) { TripStore.points(file) }
    }
    val s = remember(points) { TripFile.summarize(points) }
    val route = remember(points) { points.filter { it.goodFix }.map { it.lat!! to it.lon!! } }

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
                "Wheel" to s.wheelName.ifEmpty { "not recorded" },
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
        // Use this trip's GPS speed check for the connected wheel (helps trips recorded before wheel names were saved).
        val wheel = settings.wheelName
        if (s.calibrationSeconds >= 60 && wheel.isNotEmpty() && (s.wheelName.isEmpty() || s.wheelName == wheel)) {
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
