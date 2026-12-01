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
import org.noobie.app.wheel.Units
import org.noobie.app.wheel.WheelData
import kotlin.math.floor

/** Every value Noobie knows about the wheel, grouped. */
@Composable
fun LiveDataScreen(
    data: WheelData,
    stale: Boolean,
    modifier: Modifier = Modifier,
    safeMph: Double? = null,
    limitMph: Double? = null,
) {
    val d = data
    val groups = listOf(
        "RIDING" to listOf(
            "Speed" to "${fmt(Units.kmhToMph(d.speedKmh), 1)} mph",
            "Top speed" to "${fmt(Units.kmhToMph(d.topSpeedKmh), 1)} mph",
            "Average speed" to "${fmt(Units.kmhToMph(d.avgSpeedKmh), 1)} mph",
            "Your speed alert" to "${fmt(Units.kmhToMph(d.alarmSpeedKmh), 0)} mph",
            // KingSong F6 value. Reads 12.4 mph at rest on Sean's S18 while its tiltback is set to 31 mph,
            // so what it means is not confirmed yet.
            "Wheel limit value (unconfirmed)" to if (d.wheelSpeedLimitKmh > 0) "${fmt(Units.kmhToMph(d.wheelSpeedLimitKmh), 1)} mph" else "—",
            "Load (power used)" to if (d.loadPercent >= 0) "${d.loadPercent} %" else "—",
            "Safety margin" to if (d.loadPercent >= 0) "${100 - d.loadPercent} %" else "—",
            "Preflight limit (suggested tiltback)" to (limitMph?.let {
                // km/h rounded DOWN so a tiltback set in km/h is never above the limit
                "${fmt(it, 0)} mph · ${floor(it / 0.621371).toInt()} km/h"
            } ?: "—"),
            "Safe speed now (live)" to (safeMph?.let { "${fmt(it, 1)} mph" } ?: if (d.isReal) "learning…" else "—"),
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
            "Voltage" to "${fmt(d.voltage, 2)} V",
            "Current" to "${fmt(d.currentA, 2)} A",
            "Power" to "${fmt(d.powerW, 0)} W",
            "Charging" to if (d.charging) "Yes" else "No",
        ),
        "TEMPERATURE" to listOf(
            "Main board" to "${fmt(Units.celsiusToF(d.temperatureC), 0)} °F",
            "Second sensor" to (d.temperature2C?.let { "${fmt(Units.celsiusToF(it), 0)} °F" } ?: "—"),
            "Fan" to if (d.fanOn) "On" else "Off",
        ),
        "DISTANCE" to listOf(
            "This trip (wheel)" to "${fmt(Units.kmToMiles(d.tripKm), 2)} mi",
            "Wheel total" to "${fmt(Units.kmToMiles(d.totalKm), 2)} mi",
            "Wheel timer" to "${d.wheelSeconds / 60} min ${d.wheelSeconds % 60} s",
        ),
        "WHEEL" to listOf(
            "Name" to d.wheelName.ifEmpty { "—" },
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
                !d.isReal -> "Pretend wheel. Connect a real wheel in the Wheel tab."
                stale -> "No fresh data from the wheel. Showing the last values received."
                else -> ""
            }
            if (note.isNotEmpty()) {
                Text(note, color = if (stale) Warning else TextMuted, fontSize = 13.sp)
            }
            }
        }
        groups.forEach { (title, rows) ->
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
                            // Label takes the free space; a long value wraps on its own side instead of colliding.
                            Text(
                                label,
                                color = TextMuted,
                                fontSize = 15.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            )
                            Text(
                                value,
                                color = if (stale) TextMuted else TextMain,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
