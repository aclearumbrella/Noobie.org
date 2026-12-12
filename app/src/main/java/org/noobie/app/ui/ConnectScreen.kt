package org.noobie.app.ui

import org.noobie.app.alerts.SosText
import org.noobie.app.alerts.Sos
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.alerts.AlertSettings
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.trips.Maintenance
import org.noobie.app.trips.MaintenanceStore
import org.noobie.app.alerts.Voice
import org.noobie.app.ble.BlePermissions
import org.noobie.app.ble.StickLink
import org.noobie.app.ble.WheelLink
import org.noobie.app.ble.WheelLink.LinkState
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.OnAccent
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.service.RideService
import org.noobie.app.ui.theme.Critical
import org.noobie.app.ui.theme.Warning
import org.noobie.app.wheel.Units

/** Phase 2 screen: find a wheel, connect, and watch the raw data arrive. */
@Composable
fun ConnectScreen(modifier: Modifier = Modifier, onOpenMaintenance: () -> Unit = {}) {
    val context = LocalContext.current
    val devices by WheelLink.devices.collectAsState()
    val scanning by WheelLink.scanning.collectAsState()
    val status by WheelLink.status.collectAsState()
    val message by WheelLink.message.collectAsState()
    val log by WheelLink.log.collectAsState()
    val packets by WheelLink.packetCount.collectAsState()
    val wheelData by WheelLink.wheelData.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // Only Bluetooth is required; notifications are optional.
        if (BlePermissions.hasAll(context)) WheelLink.startScan()
        else WheelLink.setMessage("Noobie needs the Bluetooth (Nearby devices) permission to find your wheel.")
    }

    fun scan() {
        val missing = (BlePermissions.needed() + BlePermissions.optional())
            .filterNot { BlePermissions.granted(context, it) }
        if (missing.isEmpty()) WheelLink.startScan()
        else permissionLauncher.launch(missing.toTypedArray())
    }

    var showDiagnostics by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Top bar ----
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Wheel", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // ---- Connection status ----
        item {
            Panel(Modifier.fillMaxWidth()) {
                Label("WHEEL")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (status.state) {
                        LinkState.CONNECTED -> Accent
                        LinkState.CONNECTING, LinkState.RECONNECTING -> Warning
                        LinkState.DISCONNECTED -> TextMuted
                    }
                    Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when (status.state) {
                            LinkState.DISCONNECTED -> "Not connected"
                            else -> status.deviceName
                        },
                        color = TextMain,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (status.detail.isNotEmpty()) {
                    Text(status.detail, color = TextMuted, fontSize = 14.sp)
                }
                if (status.state != LinkState.DISCONNECTED) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        // The background service stops by itself when no wheel and no trip.
                        WheelLink.disconnect()
                    }) {
                        Text("Disconnect", color = TextMain)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Safety: Noobie never changes a wheel setting. It only listens, plus a few " +
                        "allow-listed questions (KingSong: its name; Inmotion: model and live data).",
                    color = TextMuted,
                    fontSize = 12.sp,
                )
            }
        }

        // ---- This wheel's own settings ----
        item { ThisWheelPanel() }
        item { MaintenancePanel(onOpenMaintenance) }

        // ---- Voice and alerts ----
        item { VoicePanel() }

        // ---- Trip settings ----
        item { TripSettingsPanel() }

        // ---- Units and screen ----
        item { DisplayPanel() }
        item { StickPanel() }
        item { SosPanel() }

        // ---- Scan ----
        item {
            Column(Modifier.fillMaxWidth()) {
                Button(
                    onClick = { if (scanning) WheelLink.stopScan() else scan() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                ) {
                    Text(
                        if (scanning) "Stop scanning" else "Scan for wheels",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (message.isNotEmpty()) {
                    Text(message, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }

        // ---- Devices found ----
        items(devices, key = { it.address }) { device ->
            DeviceRow(device) {
                // Start the background service first so voice + connection survive screen-off.
                RideService.start(context)
                WheelLink.connect(device)
            }
        }

        // ---- Raw data log ----
        item {
            Panel(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label("DIAGNOSTICS · $packets PACKETS")
                    OutlinedButton(onClick = { showDiagnostics = !showDiagnostics }) {
                        Text(if (showDiagnostics) "Hide" else "Show", color = TextMain)
                    }
                }
                if (showDiagnostics) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Noobie raw log", WheelLink.logAsText()))
                        Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy log", color = TextMain) }
                    OutlinedButton(onClick = { WheelLink.clearLog() }) { Text("Clear", color = TextMain) }
                }
                Spacer(Modifier.height(8.dp))
                if (log.isEmpty()) {
                    Text("Nothing yet. Connect to a wheel to see its data.", color = TextMuted, fontSize = 13.sp)
                }
                // Newest first; show the latest 60 lines on screen (Copy log gets all 300).
                log.takeLast(60).asReversed().forEach { line ->
                    Text(
                        line,
                        color = TextMain,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(device: WheelLink.FoundDevice, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(Card)
            .border(1.dp, if (device.likelyWheel) Accent else Border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(device.name, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (device.likelyWheel) "Looks like a wheel · tap to connect" else device.address,
                color = if (device.likelyWheel) Accent else TextMuted,
                fontSize = 12.sp,
            )
        }
        Text("${device.rssi} dBm", color = signalColor(device.rssi), fontSize = 13.sp)
    }
}

private fun signalColor(rssi: Int): Color = when {
    rssi > -65 -> Accent
    rssi > -85 -> TextMain
    else -> TextMuted
}

/** Voice on/off, speed alert, how often to report, and a test button. */
@Composable
private fun VoicePanel() {
    val context = LocalContext.current
    val settings by SettingsStore.settings.collectAsState()
    fun save(newSettings: AlertSettings) = SettingsStore.update(newSettings)
    val m = settings.metric

    Panel(Modifier.fillMaxWidth()) {
        Label("VOICE AND ALERTS")
        Spacer(Modifier.height(4.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Voice", color = TextMain, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = settings.voiceOn,
                onCheckedChange = { save(settings.copy(voiceOn = it)) },
                colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
            )
        }

        Spacer(Modifier.height(8.dp))
        StepperRow(
            title = "Power alarm",
            subtitle = "Warns before the motor runs out of power (cut-out risk). Load % = 100 − safety margin. " +
                if (settings.wheelName.isNotEmpty()) "Saved for ${settings.wheelName} only." else "Each wheel keeps its own.",
            value = if (settings.powerAlarmPercent == 0) "Off" else "${settings.powerAlarmPercent} %",
            onMinus = {
                val next = settings.powerAlarmPercent - 5
                save(settings.copy(powerAlarmPercent = if (next < 50) 0 else next))
            },
            onPlus = {
                val next = if (settings.powerAlarmPercent == 0) 50 else settings.powerAlarmPercent + 5
                save(settings.copy(powerAlarmPercent = next.coerceAtMost(95)))
            },
        )
        SwitchRow(
            title = "Preflight limit",
            subtitle = "Sets a careful limit for the ride and suggests it as your tiltback. " +
                "Fixed while riding (only goes down), refreshed after a 10 s stop. " +
                "Off = safe speed is information only. Noobie never changes the wheel's tiltback.",
            checked = settings.preflightLimit,
            onChange = { save(settings.copy(preflightLimit = it)) },
        )
        SwitchRow(
            title = "Safe speed voice",
            subtitle = "Says your safe speed in reports and warns when you ride above it",
            checked = settings.safeSpeedVoice,
            onChange = { save(settings.copy(safeSpeedVoice = it)) },
        )
        SwitchRow(
            title = "Quiet when stopped",
            subtitle = "Reports and battery steps wait until you're riding faster than " +
                (if (m) "10 km/h" else "6 mph") + ". Alarms always speak.",
            checked = settings.onlyWhenMoving,
            onChange = { save(settings.copy(onlyWhenMoving = it)) },
        )
        // Settings are stored in km/h and °C; the buttons step by 1 (or 5) in the rider's units.
        val speedShown = Units.wholeSpeed(settings.speedAlertKmh, m)
        val (speedMin, speedMax) = if (m) 8 to 80 else 5 to 50
        StepperRow(
            title = "Speed alert",
            subtitle = "Says your speed at or above this",
            value = "$speedShown ${Units.speedUnit(m)}",
            onMinus = {
                val next = (speedShown - 1).coerceAtLeast(speedMin)
                save(settings.copy(speedAlertKmh = Units.speedToKmh(next.toDouble(), m)))
            },
            onPlus = {
                val next = (speedShown + 1).coerceAtMost(speedMax)
                save(settings.copy(speedAlertKmh = Units.speedToKmh(next.toDouble(), m)))
            },
        )
        val tempOn = settings.tempAlarmC > 0
        val tempShown = Units.wholeTemp(settings.tempAlarmC, m)
        // 100–180 °F, or 40–80 °C
        val (tempMin, tempMax) = if (m) 40 to 80 else 100 to 180
        StepperRow(
            title = "Temperature alarm",
            subtitle = "Wheel temperature at or above this",
            value = if (!tempOn) "Off" else "$tempShown ${Units.tempUnit(m)}",
            onMinus = {
                val next = tempShown - 5
                save(settings.copy(tempAlarmC = if (!tempOn || next < tempMin) 0.0 else Units.tempToC(next.toDouble(), m)))
            },
            onPlus = {
                val next = if (!tempOn) tempMin else (tempShown + 5).coerceAtMost(tempMax)
                save(settings.copy(tempAlarmC = Units.tempToC(next.toDouble(), m)))
            },
        )

        Spacer(Modifier.height(12.dp))
        Text("Speed and battery every", color = TextMain, fontSize = 16.sp)
        Text("Only while riding", color = TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30 to "30 s", 60 to "1 min", 120 to "2 min", 0 to "Off").forEach { (seconds, label) ->
                if (settings.reportEverySec == seconds) {
                    Button(
                        onClick = {},
                        contentPadding = ChoicePadding,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    ) { Text(label) }
                } else {
                    OutlinedButton(onClick = { save(settings.copy(reportEverySec = seconds)) }, contentPadding = ChoicePadding) {
                        Text(label, color = TextMain)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Full status report every", color = TextMain, fontSize = 16.sp)
        Text("Distance, speed, wheel and phone battery", color = TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val u = Units.distanceUnit(m)
            listOf(0.5 to "½ $u", 1.0 to "1 $u", 2.0 to "2 $u", 0.0 to "Off").forEach { (step, label) ->
                val selected = settings.reportEveryDistance == step
                if (selected) {
                    Button(
                        onClick = {},
                        contentPadding = ChoicePadding,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    ) { Text(label) }
                } else {
                    OutlinedButton(onClick = { save(settings.copy(reportEveryDistance = step)) }, contentPadding = ChoicePadding) {
                        Text(label, color = TextMain)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = {
            Voice.init(context)
            Voice.speak(
                "Noobie voice check. Speed alert at ${Units.wholeSpeed(settings.speedAlertKmh, m)} ${Units.speedWords(m)}.",
                urgent = true,
            )
        }) { Text("Test voice", color = TextMain) }
    }
}

/** A setting with − and + buttons, used for alarm levels. */
@Composable
private fun StepperRow(
    title: String,
    subtitle: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    // Text on top, buttons underneath: stays readable on narrow phones and with large system fonts.
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Text(title, color = TextMain, fontSize = 16.sp)
        Text(subtitle, color = TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onMinus) { Text("−", color = TextMain, fontSize = 18.sp) }
            Text(
                value,
                color = Warning,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 88.dp).padding(horizontal = 8.dp),
            )
            OutlinedButton(onClick = onPlus) { Text("+", color = TextMain, fontSize = 18.sp) }
        }
    }
}

/** Trip recording choices. GPS route is ON by default. */
@Composable
private fun TripSettingsPanel() {
    val settings by SettingsStore.settings.collectAsState()
    Panel(Modifier.fillMaxWidth()) {
        Label("TRIPS")
        SwitchRow(
            title = "Record GPS route",
            subtitle = "Draws your ride on the map. Uses the phone's GPS while a trip is recording.",
            checked = settings.gpsRoute,
            onChange = { SettingsStore.update(settings.copy(gpsRoute = it)) },
        )
        SwitchRow(
            title = "Street map",
            subtitle = "Map tiles under your route (needs internet; the map server sees roughly where you are). Off = offline drawing.",
            checked = settings.streetMap,
            onChange = { SettingsStore.update(settings.copy(streetMap = it)) },
        )
        SwitchRow(
            title = "Auto-start trip",
            subtitle = "Start recording when the wheel connects",
            checked = settings.autoStartTrip,
            onChange = { SettingsStore.update(settings.copy(autoStartTrip = it)) },
        )
    }
}

/** Settings saved for the connected wheel only: speed correction (the power alarm is in Voice). */
@Composable
private fun ThisWheelPanel() {
    val settings by SettingsStore.settings.collectAsState()
    if (settings.wheelName.isEmpty()) return
    Panel(Modifier.fillMaxWidth()) {
        Label("THIS WHEEL · ${settings.wheelName}")
        Spacer(Modifier.height(4.dp))
        val measured = settings.speedFactorSeconds >= AlertSettings.MIN_CALIBRATION_SECONDS
        SwitchRow(
            title = "Correct speed and distance with GPS",
            subtitle = if (measured) {
                "Measured on your rides: ${speedErrorText(settings.speedFactor)} " +
                    "(${settings.speedFactorSeconds / 60} min of GPS). " +
                    "Speed, distance, alarms and limits use the corrected numbers."
            } else {
                "Not measured yet. Ride with GPS on (a trip of a few minutes above 8 mph) " +
                    "and Noobie measures it by itself."
            },
            checked = settings.speedCorrection,
            onChange = { SettingsStore.update(settings.copy(speedCorrection = it)) },
        )
    }
}

/** Units (US or metric) and lock-screen display. */
/** Emergency contact for the SOS button on the Noobie Stick. */
@Composable
private fun SosPanel() {
    val context = LocalContext.current
    val sos by Sos.state.collectAsState()
    var name by remember { mutableStateOf(SettingsStore.sosName()) }
    var number by remember { mutableStateOf(SettingsStore.sosNumber()) }
    var note by remember { mutableStateOf("") }
    var permsOk by remember { mutableStateOf(Sos.hasPermissions(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permsOk = Sos.hasPermissions(context)
        note = if (permsOk) "Saved. Tap \"Send a test text\" to check it works."
        else "Saved, but Noobie needs SMS and Phone permission to send the text and call."
    }
    Panel(Modifier.fillMaxWidth()) {
        Label("EMERGENCY CONTACT (SOS)")
        Spacer(Modifier.height(4.dp))
        Text(
            "Hold both buttons on the Noobie Stick for 3 seconds. After a 10-second countdown (any button " +
                "cancels), Noobie texts this person your location and then calls them. Android doesn't let apps " +
                "call 911 by themselves, so also set up your phone's own Emergency SOS.",
            color = TextMuted, fontSize = 12.sp,
        )
        if (sos.phase != Sos.Phase.IDLE) {
            Spacer(Modifier.height(6.dp))
            Text(
                when (sos.phase) {
                    Sos.Phase.COUNTDOWN -> "EMERGENCY in ${sos.secondsLeft} s"
                    else -> sos.message
                },
                color = Warning, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            )
            if (sos.phase == Sos.Phase.COUNTDOWN) {
                Button(
                    onClick = { Sos.cancel() },
                    colors = ButtonDefaults.buttonColors(containerColor = Warning, contentColor = OnAccent),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Cancel emergency") }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true,
            label = { Text("Name (for example: Mom)") }, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = number, onValueChange = { number = it }, singleLine = true,
            label = { Text("Mobile number") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (!SosText.looksLikeNumber(number)) {
                        note = "That doesn't look like a phone number."
                    } else {
                        SettingsStore.setSos(name, number)
                        val missing = listOf(Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE)
                            .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
                        if (missing.isEmpty()) {
                            permsOk = true
                            note = "Saved. Tap \"Send a test text\" to check it works."
                        } else {
                            launcher.launch(missing.toTypedArray())
                        }
                    }
                },
                contentPadding = ChoicePadding,
            ) { Text("Save", color = TextMain) }
            OutlinedButton(
                onClick = {
                    note = if (Sos.sendTest(context) { ok ->
                            note = if (ok) "Test text sent. Ask them if it arrived."
                            else "The phone couldn't send it (no signal, or texting blocked by your carrier)."
                        }
                    ) "Sending test text…"
                    else "Couldn't send. Save a number and allow SMS first (see below)."
                },
                enabled = SosText.looksLikeNumber(SettingsStore.sosNumber()),
                contentPadding = ChoicePadding,
            ) { Text("Send a test text", color = TextMain) }
        }
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(note, color = TextMuted, fontSize = 13.sp)
        }
        // What Android currently allows. Re-checked every 2 s while this panel is on screen,
        // so it updates when you come back from Noobie's App info.
        var canText by remember { mutableStateOf(Sos.canText(context)) }
        var canCall by remember { mutableStateOf(Sos.canCall(context)) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            while (true) {
                canText = Sos.canText(context)
                canCall = Sos.canCall(context)
                permsOk = canText && canCall
                kotlinx.coroutines.delay(2_000)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Texting: " + (if (canText) "allowed" else "BLOCKED") + "  ·  Calling: " + (if (canCall) "allowed" else "BLOCKED"),
            color = if (canText && canCall) TextMain else Warning, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        )
        if (!canText || !canCall) {
            Text(
                "Android blocks texting for apps installed from a file (not the Play Store) until you allow it: " +
                    "tap the button below, then the ⋮ menu (top right) → Allow restricted settings → confirm. " +
                    "Then Permissions → SMS → Allow, and Phone → Allow. If you don't see Allow restricted settings, " +
                    "first tap Permissions → SMS once (it will say it's blocked), go back, and look again.",
                color = TextMuted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(android.net.Uri.fromParts("package", context.packageName, null))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
                contentPadding = ChoicePadding,
            ) { Text("Open Noobie's App info", color = TextMain) }
        }
    }
}

/** Wrist display: an M5Stack StickS3 running the Noobie Stick firmware (flash it from the website). */
/** Maintenance diary summary for the connected (or last) wheel; opens the full diary. */
@Composable
private fun MaintenancePanel(onOpen: () -> Unit) {
    val context = LocalContext.current
    remember { MaintenanceStore.load(context) }
    val entries by MaintenanceStore.entries.collectAsState()
    val intervals by MaintenanceStore.intervals.collectAsState()
    val settings by SettingsStore.settings.collectAsState()
    val live by WheelLink.wheelData.collectAsState()
    val wheel = live?.wheelName?.takeIf { it.isNotEmpty() } ?: settings.wheelName
    val odo = live?.takeIf { it.wheelName == wheel && it.totalKm > 0 }?.totalKm
    val due = remember(entries, intervals, wheel, odo) {
        if (wheel.isEmpty()) emptyList()
        else Maintenance.due(entries, wheel, intervals, System.currentTimeMillis(), odo).filter { !it.never }
    }
    Panel(Modifier.fillMaxWidth()) {
        Label("MAINTENANCE")
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                wheel.isEmpty() -> "Tire and suspension pressures, other work, and reminders."
                due.isEmpty() -> "$wheel: nothing due."
                else -> "$wheel: " + due.joinToString(", ") { it.kind.label.lowercase() } + " due"
            },
            color = if (due.isEmpty()) TextMain else Warning, fontSize = 16.sp,
        )
        if (wheel.isNotEmpty()) {
            Maintenance.leak(entries, wheel)?.let { Text(it.text, color = Critical, fontSize = 15.sp) }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onOpen, contentPadding = ChoicePadding) {
            Text("Open maintenance diary", color = TextMain)
        }
    }
}

@Composable
private fun StickPanel() {
    val context = LocalContext.current
    val state by StickLink.state.collectAsState()
    val name by StickLink.stickName.collectAsState()
    val saved = remember(state) { SettingsStore.stickAddress() }
    Panel(Modifier.fillMaxWidth()) {
        Label("WRIST DISPLAY (NOOBIE STICK)")
        Spacer(Modifier.height(4.dp))
        Text(
            when (state) {
                StickLink.State.CONNECTED -> "Connected" + (if (name.isNotEmpty()) " · $name" else "")
                StickLink.State.SEARCHING -> "Looking for your stick… turn it on and keep it close."
                StickLink.State.CONNECTING -> "Connecting to your stick…"
                StickLink.State.NOT_FOUND -> "No stick found. Is it on, with the Noobie Stick firmware?"
                StickLink.State.NONE -> if (saved.isNotEmpty()) "Stick saved. It connects while Noobie is connected to a wheel."
                else "None yet."
            },
            color = TextMain, fontSize = 16.sp,
        )
        Text(
            "An M5Stack StickS3 shows speed, battery and a green/yellow/red load bar. " +
                "Noobie stays the only thing connected to the wheel. Front button: Noobie says your status; hold it to mark a hazard. " +
                "Side button: next screen. Load the firmware from the Noobie website (Wrist display page).",
            color = TextMuted, fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { StickLink.search(context) },
                enabled = state != StickLink.State.SEARCHING,
                contentPadding = ChoicePadding,
            ) { Text(if (saved.isEmpty()) "Find my stick" else "Find again", color = TextMain) }
            if (saved.isNotEmpty()) {
                OutlinedButton(onClick = { StickLink.forget() }, contentPadding = ChoicePadding) {
                    Text("Forget", color = TextMain)
                }
            }
        }
    }
}

@Composable
private fun DisplayPanel() {
    val settings by SettingsStore.settings.collectAsState()
    Panel(Modifier.fillMaxWidth()) {
        Label("UNITS AND SCREEN")
        Spacer(Modifier.height(4.dp))
        Text("Units", color = TextMain, fontSize = 16.sp)
        Text("Your alarm settings keep their real value when you switch (15 mph becomes 24 km/h)", color = TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to "US · mph, °F", true to "Metric · km/h, °C").forEach { (metric, label) ->
                if (settings.metric == metric) {
                    Button(
                        onClick = {},
                        contentPadding = ChoicePadding,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    ) { Text(label) }
                } else {
                    OutlinedButton(
                        onClick = { SettingsStore.update(settings.copy(metric = metric)) },
                        contentPadding = ChoicePadding,
                    ) { Text(label, color = TextMain) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow(
            title = "Show over lock screen",
            subtitle = "If the screen locks, waking the phone shows the ride screen without unlocking. " +
                "Tip: the lock button on the Ride screen stops accidental touches.",
            checked = settings.showOnLockScreen,
            onChange = { SettingsStore.update(settings.copy(showOnLockScreen = it)) },
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontSize = 16.sp)
            Text(subtitle, color = TextMuted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
        )
    }
}

/** Tighter padding so four choice buttons fit on one row. */
internal val ChoicePadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
