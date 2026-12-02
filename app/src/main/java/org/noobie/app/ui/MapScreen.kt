package org.noobie.app.ui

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

/** Live route of the trip being recorded, on a street map (or offline drawing if Street map is off). */
@Composable
fun MapScreen(modifier: Modifier = Modifier) {
    val trip by TripRecorder.state.collectAsState()
    val route by TripRecorder.route.collectAsState()
    val loc by LocationTracker.location.collectAsState()
    val settings by SettingsStore.settings.collectAsState()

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
            Panel(Modifier.fillMaxWidth()) {
                Label("NOT RECORDING")
                Text(
                    "Tap Start trip on the Ride screen to see your route here as you ride. " +
                        "Saved trips and their routes are in the Trips tab.",
                    color = TextMuted, fontSize = 15.sp,
                )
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
            StreetMap(route, current, follow = true, modifier = mapModifier)
        } else {
            RouteCanvas(route, current, mapModifier)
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
