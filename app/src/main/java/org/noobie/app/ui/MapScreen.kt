package org.noobie.app.ui

import org.noobie.app.ui.theme.Warning
import org.noobie.app.trips.PlannedRoute
import org.noobie.app.trips.HazardStore
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.OutlinedButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.noobie.app.trips.TripStore
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.trips.LocationTracker
import org.noobie.app.trips.TripRecorder
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.wheel.Units

/**
 * While recording: the live route, on a street map (or offline drawing if Street map is off).
 * Not recording: every route you've ridden, drawn faintly so roads you ride often look brighter.
 */
@Composable
fun MapScreen(modifier: Modifier = Modifier) {
    val trip by TripRecorder.state.collectAsState()
    val route by TripRecorder.route.collectAsState()
    val loc by LocationTracker.location.collectAsState()
    val settings by SettingsStore.settings.collectAsState()
    val context = LocalContext.current
    val planned by PlannedRoute.route.collectAsState()
    val hazardList by HazardStore.hazards.collectAsState()
    val hazards = remember(hazardList) { hazardList.map { it.lat to it.lon } }
    val plannedPts = planned?.points ?: emptyList()
    var note by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            HazardStore.load(context)
            PlannedRoute.load(context)
        }
    }
    val pickGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            note = PlannedRoute.import(context, uri)
                ?: PlannedRoute.route.value?.let { "Loaded \"${it.name}\" · ${distanceText(it.lengthKm, settings.metric)}" } ?: ""
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Map", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (!trip.recording) {
            val pieces by produceState<List<List<Pair<Double, Double>>>?>(null) {
                value = withContext(Dispatchers.IO) { TripStore.allRoutePieces(context) }
            }
            val all = pieces
            when {
                all == null -> Text("Loading your routes…", color = TextMuted)
                all.isEmpty() && plannedPts.isEmpty() && hazards.isEmpty() -> Panel(Modifier.fillMaxWidth()) {
                    Label("NOT RECORDING")
                    Text(
                        "Tap Start trip on the Ride screen to see your route here as you ride. " +
                            "Once you have trips with GPS, all your routes show up here.",
                        color = TextMuted, fontSize = 15.sp,
                    )
                }
                else -> {
                    Text(
                        "All your routes (roads you ride often look brighter)" +
                            (if (plannedPts.isNotEmpty()) ", your planned route (dashed)" else "") +
                            (if (hazards.isNotEmpty()) " and hazards (orange)" else "") + ".",
                        color = TextMuted, fontSize = 14.sp,
                    )
                    val allModifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                    if (settings.streetMap) {
                        StreetMap(
                            emptyList(), null, follow = false, modifier = allModifier, background = all,
                            planned = plannedPts, hazards = hazards,
                        )
                    } else {
                        RouteCanvas(emptyList(), null, allModifier, background = all, planned = plannedPts, hazards = hazards)
                    }
                }
            }
            // Route and hazard controls
            Panel(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Label("PLANNED ROUTE")
                Text(
                    planned?.let { "${it.name} · ${distanceText(it.lengthKm, settings.metric)}" }
                        ?: "None. Load a .gpx file (from Komoot, Strava, RideWithGPS, gpx.studio…).",
                    color = TextMain, fontSize = 14.sp,
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickGpx.launch(arrayOf("*/*")) }, contentPadding = ChoicePadding) {
                        Text(if (planned == null) "Load GPX route" else "Load another", color = TextMain)
                    }
                    if (planned != null) {
                        OutlinedButton(onClick = { PlannedRoute.clear(context); note = "" }, contentPadding = ChoicePadding) {
                            Text("Clear route", color = TextMain)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Label("HAZARDS")
                Text(
                    if (hazards.isEmpty()) "None marked. Hold the Noobie Stick's front button, or tap Mark hazard here " +
                        "on this tab while riding. Noobie says \"Hazard ahead\" when you come near one."
                    else "${hazards.size} marked. Noobie says \"Hazard ahead\" when you come near one.",
                    color = TextMain, fontSize = 14.sp,
                )
                if (hazards.isNotEmpty()) {
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { HazardStore.deleteLast(context) }, contentPadding = ChoicePadding) {
                            Text("Delete newest", color = TextMain)
                        }
                        OutlinedButton(
                            onClick = {
                                if (confirmClear) { HazardStore.clearAll(context); confirmClear = false } else confirmClear = true
                            },
                            contentPadding = ChoicePadding,
                        ) { Text(if (confirmClear) "Tap again to clear all" else "Clear all", color = if (confirmClear) Warning else TextMain) }
                    }
                }
                if (note.isNotEmpty()) Text(note, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
            return@Column
        }

        val current = loc?.let { it.latitude to it.longitude }
        val mapModifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .clip(RoundedCornerShape(20.dp))
        if (settings.streetMap) {
            // Follows your position (Sean's choice: always follow the route).
            StreetMap(route, current, follow = true, modifier = mapModifier, planned = plannedPts, hazards = hazards)
        } else {
            RouteCanvas(route, current, mapModifier, planned = plannedPts, hazards = hazards)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = {
                    note = if (HazardStore.markHere(context) != null) "Hazard marked." else "No GPS position yet. Try again in a moment."
                },
                contentPadding = ChoicePadding,
            ) { Text("Mark hazard here", color = Warning) }
            if (note.isNotEmpty()) Text(note, color = TextMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        }

        val l = loc
        val m = settings.metric
        // Short lengths: feet (US) or metres (metric).
        fun len(meters: Double) = if (m) "${fmt(meters, 0)} m" else "${fmt(meters * 3.28084, 0)} ft"
        Panel(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Field("TRIP", distanceText(trip.summary.distanceKm, m))
                Field("TIME", duration(trip.summary.durationSec))
                Field("GPS SPEED", if (l != null && l.hasSpeed()) speedText(l.speed * 3.6, m) else "—")
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Field("ALTITUDE", if (l != null && l.hasAltitude()) len(l.altitude) else "—")
                Field("HEADING", if (l != null && l.hasBearing()) "${fmt(l.bearing.toDouble(), 0)}°" else "—")
                Field("GPS ±", if (l != null && l.hasAccuracy()) len(l.accuracy.toDouble()) else "no fix")
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column {
        Label(label)
        Text(value, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}
