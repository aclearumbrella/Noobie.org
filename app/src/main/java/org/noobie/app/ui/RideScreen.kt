package org.noobie.app.ui

import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import org.noobie.app.wheel.ChargeEstimator
import org.noobie.app.alerts.Guard
import org.noobie.app.alerts.Charging
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.ble.StickPacket
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.Critical
import org.noobie.app.ui.theme.Ground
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
    /** Recorded trip distance in km (shown in the TRIP tile while recording). */
    tripKm: Double? = null,
    onTripClick: () -> Unit = {},
    /** Safe speed in km/h for a real wheel; null = not known yet. */
    safeKmh: Double? = null,
    /** Preflight limit in km/h, a whole number in the rider's units (shown instead of the live safe speed). */
    limitKmh: Double? = null,
    /** The power (load) alarm %, for colouring the LOAD tile the same way as the Noobie Stick. */
    loadAlarmPercent: Int = 80,
    /** Locks the screen against accidental touches (gloves, pockets). */
    onLockClick: () -> Unit = {},
    /** True when no wheel is connected (or it hasn't sent anything yet): show that instead of numbers. */
    noWheel: Boolean = false,
    /** Connected, but this brand isn't supported yet (e.g. Inmotion). */
    unsupported: Boolean = false,
    /** Connected to a supported wheel, but no numbers have arrived yet. */
    waitingForData: Boolean = false,
) {
    val m = LocalMetric.current
    val charge by Charging.state.collectAsState()
    val guard by Guard.state.collectAsState()
    var guardNote by remember { mutableStateOf("") }
    // Fit any phone: big numbers shrink on shorter screens (or with a large system font, e.g. Samsung's
    // default), and if it still doesn't fit, the middle scrolls. Start trip always stays on screen.
    BoxWithConstraints(modifier.fillMaxSize()) {
        val fit = (maxHeight.value / FULL_LAYOUT_HEIGHT_DP).coerceIn(0.6f, 1f)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp * fit),
        ) {
            Header(linkText, linkOn, onLinkClick, onLockClick)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp * fit),
            ) {
                if (guard.phase == Guard.Phase.ALARM) GuardAlarmPanel(guard.reason) { Guard.disarm() }
                if (noWheel) {
                    NoWheelPanel(linkText, onLinkClick, unsupported, waitingForData)
                } else {
                    charge?.let { ChargingPanel(it, fit) }
                    SpeedPanel(data, stale, limitKmh ?: safeKmh, isLimit = limitKmh != null, metric = m, fit = fit)
                    BatteryPanel(data, fit)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Tile("TEMP", fmt(Units.temp(data.temperatureC, m), 0), Units.tempUnit(m), fit, Modifier.weight(0.8f))
                        LoadTile(data.loadPercent, loadAlarmPercent, fit, Modifier.weight(1.2f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Tile("POWER", fmt(data.powerW, 0), "W", fit, Modifier.weight(1f))
                        Tile("TRIP", fmt(Units.distance(tripKm ?: data.tripKm, m), 2), Units.distanceUnit(m), fit, Modifier.weight(1f))
                    }
                }
            }
            if (guardNote.isNotEmpty()) {
                Text(guardNote, color = Warning, fontSize = 14.sp)
                LaunchedEffect(guardNote) {
                    kotlinx.coroutines.delay(5_000)
                    guardNote = ""
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Anti-theft guard: only offered while parked and not recording.
            if (!tripRecording || guard.phase != Guard.Phase.OFF) {
                val on = guard.phase != Guard.Phase.OFF
                OutlinedButton(
                    onClick = {
                        if (on) Guard.disarm()
                        else Guard.arm(data.takeIf { !noWheel }, !noWheel && !stale)?.let { guardNote = it }
                    },
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (on) Warning else Border),
                ) {
                    Text(if (on) "Guard ON" else "Guard", color = if (on) Warning else TextMain, fontWeight = FontWeight.SemiBold)
                }
            }
            Button(
                onClick = onTripClick,
                modifier = Modifier
                    .weight(1f)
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** Charging: battery %, charging speed and time to 80 %, 90 % and full. */
@Composable
private fun ChargingPanel(e: ChargeEstimator.Estimate, fit: Float) {
    Panel(Modifier.fillMaxWidth()) {
        Label(
            when {
                e.full -> "CHARGED"
                e.toppingUp -> "TOPPING UP"
                else -> "CHARGING"
            },
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${e.percent}", color = Accent, fontSize = bigNumber(56f, fit), fontWeight = FontWeight.Bold)
            Text(" %", color = TextMuted, fontSize = 20.sp, modifier = Modifier.padding(bottom = 10.dp))
            Spacer(Modifier.weight(1f))
            e.ratePerHour?.let {
                Text("+${it.toInt()} % / hour", color = TextMain, fontSize = 16.sp, modifier = Modifier.padding(bottom = 12.dp))
            }
        }
        val lines = buildList {
            fun eta(label: String, target: Int, minutes: Int?) {
                if (e.percent < target && minutes != null) add("$label in ${ChargeEstimator.duration(minutes)}")
            }
            eta("80 %", 80, e.minutesTo80)
            eta("90 %", 90, e.minutesTo90)
            eta("Full", 100, e.minutesToFull)
        }
        Text(
            when {
                e.full -> "Should be full: unplug once the charger light is green."
                e.toppingUp -> "Charger is topping up and balancing the cells. Leave it on until its light turns green."
                lines.isEmpty() -> "Measuring charging speed (takes about 5 minutes)…"
                else -> lines.joinToString("  ·  ")
            },
            color = TextMuted, fontSize = 14.sp,
        )
    }
}

/** The guard went off: big, red, impossible to miss, with one button to stop it. */
@Composable
private fun GuardAlarmPanel(reason: String, onStop: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Critical)
            .padding(18.dp),
    ) {
        Text("GUARD ALARM", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(reason, color = TextMain, fontSize = 16.sp)
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = TextMain, contentColor = Ground),
        ) { Text("Stop alarm", fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
    }
}

/** Screen height (dp) the full-size Ride layout needs; shorter screens scale the big numbers down. */
private const val FULL_LAYOUT_HEIGHT_DP = 740f

/**
 * Size for the big ride numbers. They follow the screen size, not the phone's font-size setting
 * (they are already huge, and a large system font would push the panels off the screen).
 */
@Composable
private fun bigNumber(sp: Float, fit: Float): TextUnit = (sp * fit / LocalDensity.current.fontScale).sp

@Composable
private fun Header(linkText: String, linkOn: Boolean, onLinkClick: () -> Unit, onLockClick: () -> Unit) {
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
        Spacer(Modifier.weight(1f))
        // Touch lock: one tap locks; hold the bar at the bottom to unlock.
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Card)
                .border(1.dp, Border, CircleShape)
                .clickable(role = Role.Button, onClickLabel = "Lock screen", onClick = onLockClick),
            contentAlignment = Alignment.Center,
        ) {
            PadlockIcon(locked = true, color = TextMain, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .widthIn(max = 200.dp)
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
            Text(
                text = linkText,
                color = TextMain,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SpeedPanel(
    data: WheelData,
    stale: Boolean,
    safeKmh: Double?,
    isLimit: Boolean = false,
    metric: Boolean = false,
    fit: Float = 1f,
) {
    val overAlarm = data.speedKmh >= data.alarmSpeedKmh - 1e-6
    // Safe speed (real wheel, model learned): the bar fills toward it; orange from 90 %.
    val nearSafe = safeKmh != null && safeKmh > 0 && data.speedKmh >= safeKmh * 0.9
    // Stale = the wheel stopped sending. Grey out the number so it can't be mistaken for live.
    val speedColor = when {
        stale -> TextMuted
        nearSafe || overAlarm -> Warning
        else -> TextMain
    }
    val fraction = when {
        safeKmh != null && safeKmh > 0 -> (data.speedKmh / safeKmh).toFloat()
        data.alarmSpeedKmh > 0 -> (data.speedKmh / data.alarmSpeedKmh).toFloat()
        else -> 0f
    }

    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(if (stale) "SPEED · NO DATA FROM WHEEL" else "SPEED")
            Label(Units.speedUnit(metric).uppercase())
        }
        Text(
            text = fmt(Units.speed(data.speedKmh, metric), 1),
            style = NumberStyle.copy(fontSize = bigNumber(110f, fit), lineHeight = bigNumber(110f, fit)),
            color = speedColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Bar(fraction, if (nearSafe || overAlarm) Warning else Accent, 10.dp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Top ${fmt(Units.speed(data.topSpeedKmh, metric), 1)} · Avg ${fmt(Units.speed(data.avgSpeedKmh, metric), 1)}",
                color = TextMuted,
                fontSize = 13.sp,
            )
            Text(
                text = buildAnnotatedString {
                    when {
                        safeKmh != null -> {
                            append(if (isLimit) "Limit " else "Safe speed ")
                            withStyle(SpanStyle(color = Warning, fontWeight = FontWeight.SemiBold)) {
                                append(fmt(Units.speed(safeKmh, metric), if (isLimit) 0 else 1))
                            }
                        }
                        data.isReal -> append("Safe speed: learning…")
                        else -> {
                            append("Alarm at ")
                            withStyle(SpanStyle(color = Warning, fontWeight = FontWeight.SemiBold)) {
                                append(fmt(Units.speed(data.alarmSpeedKmh, metric), 0))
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
private fun BatteryPanel(data: WheelData, fit: Float = 1f) {
    val batteryColor = when {
        data.batteryPercent < 20 -> Critical
        data.batteryPercent < 35 -> Warning
        else -> Accent
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label("BATTERY")
                ValueWithUnit("${data.batteryPercent}", "%", bigNumber(56f, fit))
                Spacer(Modifier.height(8.dp))
                Bar(data.batteryPercent / 100f, batteryColor, 8.dp)
            }
            Spacer(Modifier.width(18.dp))
            Column(horizontalAlignment = Alignment.End) {
                Label("VOLTAGE")
                ValueWithUnit(if (data.voltageKnown) fmt(data.voltage, 1) else "—", "V", bigNumber(34f, fit))
            }
        }
    }
}

/** Shown instead of the numbers until a real wheel is connected and sending data. */
@Composable
private fun NoWheelPanel(
    linkText: String,
    onConnect: () -> Unit,
    unsupported: Boolean = false,
    waitingForData: Boolean = false,
) {
    val connecting = !unsupported &&
        (waitingForData || linkText.startsWith("Connecting") || linkText.startsWith("Reconnecting"))
    Panel(Modifier.fillMaxWidth()) {
        Label(
            when {
                unsupported -> "WHEEL NOT SUPPORTED YET"
                connecting -> "CONNECTING"
                else -> "NO WHEEL CONNECTED"
            }
        )
        Text(
            when {
                unsupported -> "Noobie is connected to this wheel but can't read its data yet. " +
                    "Supported so far: KingSong, Begode, Veteran and Inmotion V9, V11–V14."
                connecting -> "Waiting for the wheel to send data…"
                else -> "Turn your wheel on, then connect it in the Wheel tab."
            },
            color = TextMain,
            fontSize = 17.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        if (!connecting) {
            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
            ) {
                Text(
                    if (unsupported) "Choose another wheel" else "Connect a wheel",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, unit: String, fit: Float = 1f, modifier: Modifier = Modifier) {
    Panel(modifier, radius = 16.dp) {
        Label(label)
        ValueWithUnit(value, unit, bigNumber(32f, fit))
    }
}

/**
 * LOAD, coloured like the Noobie Stick: green below alarm − 20, yellow up to the alarm, red at or over it.
 * A small bar shows how close the load is to the alarm.
 */
@Composable
private fun LoadTile(load: Int, alarm: Int, fit: Float, modifier: Modifier = Modifier) {
    val known = load >= 0
    val color = when (StickPacket.band(load.takeIf { known }, alarm)) {
        StickPacket.Band.RED -> Critical
        StickPacket.Band.YELLOW -> Warning
        StickPacket.Band.GREEN -> Accent
        StickPacket.Band.UNKNOWN -> TextMain
    }
    Panel(modifier, radius = 16.dp) {
        Label("LOAD")
        ValueWithUnit(if (known) "$load" else "—", "%", bigNumber(32f, fit), color)
        if (known) {
            Spacer(Modifier.height(6.dp))
            Bar((load.toFloat() / alarm.coerceAtLeast(1)).coerceIn(0f, 1f), color, 4.dp)
        }
    }
}

// Shows the screen in Android Studio's preview pane without a phone.
@Preview(showBackground = true, backgroundColor = 0xFF0B0E13, widthDp = 390, heightDp = 844)
@Composable
private fun RideScreenPreview() {
    NoobieTheme {
        RideScreen(
            data = WheelData(
                wheelName = "KS-S18 (preview)",
                connected = true,
                isReal = true,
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
            linkText = "KS-S18 (preview)",
            linkOn = true,
            onLinkClick = {},
        )
    }
}
