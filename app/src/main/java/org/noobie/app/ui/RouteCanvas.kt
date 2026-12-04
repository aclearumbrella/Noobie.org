package org.noobie.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.Ground
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.Warning
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a GPS route as a line, scaled to fit (no map tiles yet — those come in Phase 6).
 * Start = white dot, end/current position = orange dot.
 */
@Composable
fun RouteCanvas(
    route: List<Pair<Double, Double>>,
    current: Pair<Double, Double>?,
    modifier: Modifier = Modifier,
    /** Other routes drawn faintly underneath (all-routes heatmap). */
    background: List<List<Pair<Double, Double>>> = emptyList(),
    /** Planned route (GPX), dashed white. */
    planned: List<Pair<Double, Double>> = emptyList(),
    /** Marked hazards, orange dots. */
    hazards: List<Pair<Double, Double>> = emptyList(),
) {
    Canvas(modifier) {
        drawRect(Card)
        // Faint grid so the route has something to sit on.
        val step = 40.dp.toPx()
        var gx = step
        while (gx < size.width) {
            drawLine(Border, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
            gx += step
        }
        var gy = step
        while (gy < size.height) {
            drawLine(Border, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
            gy += step
        }

        val all = (if (current != null) route + current else route) + background.flatten() + planned
        if (all.isEmpty()) return@Canvas

        val minLat = all.minOf { it.first }
        val maxLat = all.maxOf { it.first }
        val minLon = all.minOf { it.second }
        val maxLon = all.maxOf { it.second }
        // Longitude degrees shrink toward the poles; correct so the shape isn't stretched.
        val kx = cos(Math.toRadians((minLat + maxLat) / 2))
        val w = max((maxLon - minLon) * kx, 0.0003)
        val h = max(maxLat - minLat, 0.0003)
        val pad = 28.dp.toPx()
        val scale = min((size.width - 2 * pad) / w, (size.height - 2 * pad) / h)
        val offX = (size.width - (maxLon - minLon) * kx * scale) / 2
        val offY = (size.height - (maxLat - minLat) * scale) / 2

        fun pt(p: Pair<Double, Double>) = Offset(
            (offX + (p.second - minLon) * kx * scale).toFloat(),
            (offY + (maxLat - p.first) * scale).toFloat(),
        )

        background.filter { it.size >= 2 }.forEach { piece ->
            val path = Path()
            piece.forEachIndexed { i, p ->
                val o = pt(p)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            drawPath(
                path, Accent.copy(alpha = 0.35f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        if (planned.size >= 2) {
            val path = Path()
            planned.forEachIndexed { i, p ->
                val o = pt(p)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            drawPath(
                path, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f),
                style = Stroke(
                    width = 2.5.dp.toPx(), join = StrokeJoin.Round,
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                ),
            )
        }
        hazards.forEach { h ->
            if (h.first in minLat..maxLat && h.second in minLon..maxLon) {
                drawCircle(androidx.compose.ui.graphics.Color(0xFFF5A524), radius = 5.dp.toPx(), center = pt(h))
            }
        }
        if (route.size >= 2) {
            val path = Path()
            route.forEachIndexed { i, p ->
                val o = pt(p)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            drawPath(
                path, Accent,
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        route.firstOrNull()?.let {
            drawCircle(TextMain, radius = 6.dp.toPx(), center = pt(it))
            drawCircle(Ground, radius = 3.dp.toPx(), center = pt(it))
        }
        (current ?: route.lastOrNull())?.let {
            drawCircle(TextMain, radius = 9.dp.toPx(), center = pt(it))
            drawCircle(Warning, radius = 7.dp.toPx(), center = pt(it))
        }
    }
}
