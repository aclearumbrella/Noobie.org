package org.noobie.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.NumberStyle
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.TextMuted
import org.noobie.app.ui.theme.Track
import org.noobie.app.wheel.Units
import java.util.Locale

// Building blocks shared by all screens.

/** Rounded dark card. */
@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Card)
            .border(1.dp, Border, shape)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        content = content,
    )
}

/** Small grey caps label, e.g. "SPEED". */
@Composable
internal fun Label(text: String) {
    Text(
        text = text,
        color = TextMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
    )
}

/** Big number with a smaller grey unit after it. */
@Composable
internal fun ValueWithUnit(value: String, unit: String, size: TextUnit, color: Color = TextMain) {
    Text(
        text = buildAnnotatedString {
            append(value)
            withStyle(SpanStyle(color = TextMuted, fontSize = size * 0.5f)) { append(" $unit") }
        },
        style = NumberStyle.copy(fontSize = size),
        color = color,
    )
}

/** Horizontal fill bar, fraction 0..1. */
@Composable
internal fun Bar(fraction: Float, color: Color, height: Dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(Track)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(color)
        )
    }
}

internal fun fmt(value: Double, decimals: Int): String =
    String.format(Locale.US, "%.${decimals}f", value)

// ---- Units ----

/** True when the rider chose metric (km/h, km, °C). Set once in MainActivity from the settings. */
val LocalMetric = compositionLocalOf { false }

/** e.g. "15.2 mph" or "24.5 km/h". */
internal fun speedText(kmh: Double, metric: Boolean, decimals: Int = 1): String =
    "${fmt(Units.speed(kmh, metric), decimals)} ${Units.speedUnit(metric)}"

/** e.g. "2.31 mi" or "3.72 km". */
internal fun distanceText(km: Double, metric: Boolean, decimals: Int = 2): String =
    "${fmt(Units.distance(km, metric), decimals)} ${Units.distanceUnit(metric)}"

/** e.g. "59 °F" or "15 °C". */
internal fun tempText(c: Double, metric: Boolean): String =
    "${fmt(Units.temp(c, metric), 0)} ${Units.tempUnit(metric)}"
