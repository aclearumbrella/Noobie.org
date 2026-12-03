package org.noobie.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.ui.theme.Warning
import org.noobie.app.alerts.RideAlerts
import org.noobie.app.wheel.Units
import org.noobie.app.wheel.WheelData
import kotlin.math.floor

/** Every value Noobie knows about the wheel, grouped. */
@Composable
fun LiveDataScreen(
    data: WheelData,
    stale: Boolean,
    modifier: Modifier = Modifier,
    /** Live safe speed in km/h (null = not known yet). */
    safeKmh: Double? = null,
    /** Preflight limit in km/h (a whole number in the rider's units). */
    limitKmh: Double? = null,
) {
    val d = data
    val m = LocalMetric.current
    val groups = listOf(
        "RIDING" to listOf(
            "Speed" to speedText(d.speedKmh, m),
            "Top speed" to speedText(d.topSpeedKmh, m),
            "Average speed" to speedText(d.avgSpeedKmh, m),
            "Your speed alert" to speedText(d.alarmSpeedKmh, m, 0),
            // KingSong F6 value. Reads 12.4 mph (20 km/h) at rest on Sean's S18 while its tiltback is set to
            // 31 mph. EUC World shows the same number as "Speed Limit", so it is the wheel's own value;
            // why it is low at rest is not confirmed yet.
            "Wheel limit value (unconfirmed)" to if (d.wheelSpeedLimitKmh > 0) speedText(d.wheelSpeedLimitKmh, m) else "—",
            // Some wheels (older Begode boards, the oldest Shermans) don't report load: say so plainly,
            // because the power alarm and Safe speed can't work without it.
            "Load (power used)" to if (d.loadPercent >= 0) "${d.loadPercent} %" else if (d.isReal) "not sent by this wheel" else "—",
            "Safety margin" to if (d.loadPercent >= 0) "${100 - d.loadPercent} %" else "—",
            "Preflight limit (tiltback)" to (limitKmh?.let {
                // The other unit is rounded DOWN, so a tiltback set in that unit is never above the limit.
                val mph = floor(Units.kmhToMph(it) + 1e-6).toInt()
                val kmh = floor(it + 1e-6).toInt()
                if (d.speedFactor != 1.0) {
                    // Speed is corrected; the wheel's own app uses the wheel's uncorrected speed.
                    val shown = if (m) "$kmh km/h" else "$mph mph"
                    val app = RideAlerts.wheelAppNumber(Units.speed(it, m), d.speedFactor)
                    "$shown · app $app"
                } else if (m) "$kmh km/h · $mph mph" else "$mph mph · $kmh km/h"
            } ?: "—"),
            "Speed correction" to if (d.speedFactor != 1.0) "on · ${speedErrorText(d.speedFactor).removePrefix("wheel reads ")}" else "off",
            "Safe speed now (live)" to (safeKmh?.let { speedText(it, m) } ?: if (d.isReal) "learning…" else "—"),
            "Safe speed model" to when {
                d.modelReady -> "learned · ${d.modelSamples} samples"
                d.isReal -> "learning · ${d.modelSamples} of 50"
                else -> "—"
            },
            "Model: speed / push" to if (d.modelReady) "${fmt(d.loadK, 2)} / ${fmt(d.loadR, 2)}" else "—",
            "Battery sag" to if (d.isReal) "${fmt(d.sagVPerA, 2)} V per A" else "—",
        ),
        "BATTERY" to listOf(
            "Battery" to "${d.batteryPercent} %" + if (d.batteryGuessed) " (guessed)" else "",
            "Battery under load" to if (d.batteryUnderLoadPercent >= 0) "${d.batteryUnderLoadPercent} %" else "—",
            "Voltage" to if (d.voltageKnown) "${fmt(d.voltage, 2)} V" else "not sent by this wheel",
            "Current" to "${fmt(d.currentA, 2)} A",
            "Power" to "${fmt(d.powerW, 0)} W",
            "Charging" to if (d.charging) "Yes" else "No",
        ),
        "TEMPERATURE" to listOf(
            "Main board" to tempText(d.temperatureC, m),
            "Second sensor" to (d.temperature2C?.let { tempText(it, m) } ?: "—"),
            "Fan" to if (d.fanOn) "On" else "Off",
        ),
        "DISTANCE" to listOf(
            "This trip (wheel)" to distanceText(d.tripKm, m),
            "Wheel total" to distanceText(d.totalKm, m),
            "Wheel timer" to "${d.wheelSeconds / 60} min ${d.wheelSeconds % 60} s",
        ),
        "WHEEL" to listOf(
            "Name" to d.wheelName.ifEmpty { "—" },
            "Brand" to d.brand.ifEmpty { "—" },
            "Model" to d.model.ifEmpty { "—" },
            "Firmware" to d.firmware.ifEmpty { "—" },
            "Battery pack" to if (d.voltageClass > 0) "${d.voltageClass} V" else "—",
        ),
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
            Text(
                "Live data",
                color = TextMain,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
            val note = when {
                !d.isReal -> "No wheel connected. Connect one in the Wheel tab."
                stale -> "No fresh data from the wheel. Showing the last values received."
                else -> ""
            }
            if (note.isNotEmpty()) {
                Text(note, color = if (stale) Warning else TextMuted, fontSize = 13.sp)
            }
            }
        }
        // No wheel: no numbers to show (never zeros that could be mistaken for real readings).
        if (d.isReal) groups.forEach { (title, rows) ->
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Label(title)
                    Spacer(Modifier.height(4.dp))
                    rows.forEach { (label, value) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Label and value each get about half the row, so neither gets squeezed
                            // into one-word lines (Samsung's large default font made labels wrap mid-word).
                            Text(
                                label,
                                color = TextMuted,
                                fontSize = 15.sp,
                                modifier = Modifier
                                    .weight(0.5f)
                                    .padding(end = 12.dp),
                            )
                            Text(
                                value,
                                color = if (stale) TextMuted else TextMain,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.5f),
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
