package org.noobie.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.Critical
import org.noobie.app.ui.theme.NoobieTheme
import org.noobie.app.ui.theme.NumberStyle
import org.noobie.app.ui.theme.OnAccent
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.ui.theme.Warning
import org.noobie.app.wheel.Units
import org.noobie.app.wheel.WheelData

/**
 * The main riding screen: big, glanceable numbers.
 * linkText / linkOn describe the real Bluetooth wheel; tapping the pill opens the Connect screen.
 */
@Composable
fun RideScreen(
    data: WheelData,
    linkText: String,
    linkOn: Boolean,
    onLinkClick: () -> Unit,
    modifier: Modifier = Modifier,
    stale: Boolean = false,
    /** True while a trip is recording. */
    tripRecording: Boolean = false,
    /** e.g. "0:12:34 · 2.31 mi" while recording. */
    tripStatus: String = "",
    /** Recorded trip distance in miles (shown in the TRIP tile while recording). */
    tripMiles: Double? = null,
    onTripClick: () -> Unit = {},
    /** Safe speed in mph for a real wheel; null = not known yet (or pretend wheel). */
    safeMph: Double? = null,
    /** Preflight limit in whole mph (shown instead of the live safe speed when set). */
    limitMph: Double? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Header(linkText, linkOn, onLinkClick)
        SpeedPanel(data, stale, limitMph ?: safeMph, isLimit = limitMph != null)
        BatteryPanel(data)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("TEMP", fmt(Units.celsiusToF(data.temperatureC), 0), "°F", Modifier.weight(1f))
            Tile("LOAD", if (data.loadPercent >= 0) "${data.loadPercent}" else "—", "%", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("POWER", fmt(data.powerW, 0), "W", Modifier.weight(1f))
            Tile("TRIP", fmt(tripMiles ?: Units.kmToMiles(data.tripKm), 2), "mi", Modifier.weight(1f))
        }
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onTripClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = if (tripRecording) {
                ButtonDefaults.buttonColors(containerColor = Warning, contentColor = OnAccent)
            } else {
                ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)
            },
        ) {
            Text(
                if (tripRecording) "Stop trip · $tripStatus" else "Start trip",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun Header(linkText: String, linkOn: Boolean, onLinkClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = buildAnnotatedString {
                append("noobie")
                withStyle(SpanStyle(color = Accent)) { append(".org") }
            },
            color = TextMain,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(50))
                .background(Card)
                .border(1.dp, Border, RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onLinkClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (linkOn) Accent else TextMuted)
            )
            Spacer(Modifier.width(8.dp))
            Text(text = linkText, color = TextMain, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SpeedPanel(data: WheelData, stale: Boolean, safeMph: Double?, isLimit: Boolean = false) {
    val mph = Units.kmhToMph(data.speedKmh)
    val overAlarm = data.speedKmh >= data.alarmSpeedKmh
    // Safe speed (real wheel, model learned): the bar fills toward it; orange from 90 %.
    val nearSafe = safeMph != null && safeMph > 0 && mph >= safeMph * 0.9
    // Stale = the wheel stopped sending. Grey out the number so it can't be mistaken for live.
    val speedColor = when {
        stale -> TextMuted
        nearSafe || overAlarm -> Warning
        else -> TextMain
    }
    val fraction = when {
        safeMph != null && safeMph > 0 -> (mph / safeMph).toFloat()
        data.alarmSpeedKmh > 0 -> (data.speedKmh / data.alarmSpeedKmh).toFloat()
        else -> 0f
    }

    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(if (stale) "SPEED · NO DATA FROM WHEEL" else "SPEED")
            Label("MPH")
        }
        Text(
            text = fmt(mph, 1),
            style = NumberStyle.copy(fontSize = 110.sp, lineHeight = 110.sp),
            color = speedColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Bar(fraction, if (nearSafe || overAlarm) Warning else Accent, 10.dp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Top ${fmt(Units.kmhToMph(data.topSpeedKmh), 1)} · Avg ${fmt(Units.kmhToMph(data.avgSpeedKmh), 1)}",
                color = TextMuted,
                fontSize = 13.sp,
            )
            Text(
                text = buildAnnotatedString {
                    when {
                        safeMph != null -> {
                            append(if (isLimit) "Limit " else "Safe speed ")
                            withStyle(SpanStyle(color = Warning, fontWeight = FontWeight.SemiBold)) {
                                append(fmt(safeMph, if (isLimit) 0 else 1))
                            }
                        }
                        data.isReal -> append("Safe speed: learning…")
                        else -> {
                            append("Alarm at ")
                            withStyle(SpanStyle(color = Warning, fontWeight = FontWeight.SemiBold)) {
                                append(fmt(Units.kmhToMph(data.alarmSpeedKmh), 1))
                            }
                        }
                    }
                },
                color = TextMuted,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun BatteryPanel(data: WheelData) {
    val batteryColor = when {
        data.batteryPercent < 20 -> Critical
        data.batteryPercent < 35 -> Warning
        else -> Accent
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label("BATTERY")
                ValueWithUnit("${data.batteryPercent}", "%", 56.sp)
                Spacer(Modifier.height(8.dp))
                Bar(data.batteryPercent / 100f, batteryColor, 8.dp)
            }
            Spacer(Modifier.width(18.dp))
            Column(horizontalAlignment = Alignment.End) {
                Label("VOLTAGE")
                ValueWithUnit(fmt(data.voltage, 1), "V", 34.sp)
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Panel(modifier, radius = 16.dp) {
        Label(label)
        ValueWithUnit(value, unit, 32.sp)
    }
}

// Shows the screen in Android Studio's preview pane without a phone.
@Preview(showBackground = true, backgroundColor = 0xFF0B0E13, widthDp = 390, heightDp = 844)
@Composable
private fun RideScreenPreview() {
    NoobieTheme {
        RideScreen(
            data = WheelData(
                wheelName = "Pretend wheel",
                connected = true,
                speedKmh = 15.8,
                topSpeedKmh = 22.7,
                avgSpeedKmh = 12.2,
                alarmSpeedKmh = 20.0,
                batteryPercent = 95,
                voltage = 81.9,
                currentA = 8.4,
                temperatureC = 15.0,
                tripKm = 5.5,
            ),
            linkText = "Pretend wheel · Connect",
            linkOn = false,
            onLinkClick = {},
        )
    }
}
