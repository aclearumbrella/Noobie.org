package org.noobie.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.TextMuted

/** The five tabs, in order. */
enum class Tab(val label: String) { RIDE("Ride"), LIVE("Live data"), TRIPS("Trips"), MAP("Map"), WHEEL("Wheel") }

private val BarBackground = Color(0xFF0F131A)

/** Bottom menu, matching the design mockup. Icons are drawn in code (no icon library needed). */
@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(BarBackground)) {
        HorizontalDivider(color = Border, thickness = 1.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.entries.forEach { tab ->
                val isSelected = tab == selected
                val color = if (isSelected) Accent else TextMuted
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(tab) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(4.dp))
                    Canvas(Modifier.size(24.dp)) { drawTabIcon(tab, color) }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label,
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/** Simple line icons on a 24×24 grid (same shapes as the mockup). */
private fun DrawScope.drawTabIcon(tab: Tab, color: Color) {
    val u = size.width / 24f
    val stroke = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    when (tab) {
        Tab.RIDE -> {
            drawArc(color, 180f, 180f, false, topLeft = p(4f, 8f), size = Size(16f * u, 16f * u), style = stroke)
            drawLine(color, p(12f, 16f), p(16f, 11f), strokeWidth = 2f * u, cap = StrokeCap.Round)
        }
        Tab.LIVE -> {
            drawLine(color, p(4f, 6f), p(20f, 6f), strokeWidth = 2f * u, cap = StrokeCap.Round)
            drawLine(color, p(4f, 12f), p(20f, 12f), strokeWidth = 2f * u, cap = StrokeCap.Round)
            drawLine(color, p(4f, 18f), p(14f, 18f), strokeWidth = 2f * u, cap = StrokeCap.Round)
        }
        Tab.TRIPS -> {
            drawCircle(color, radius = 2f * u, center = p(6f, 18f), style = stroke)
            drawCircle(color, radius = 2f * u, center = p(18f, 6f), style = stroke)
            val path = Path().apply {
                moveTo(8f * u, 18f * u); lineTo(15f * u, 18f * u); lineTo(17f * u, 15f * u)
                lineTo(15f * u, 12f * u); lineTo(9f * u, 12f * u); lineTo(7f * u, 9f * u)
                lineTo(9f * u, 6f * u); lineTo(16f * u, 6f * u)
            }
            drawPath(path, color, style = stroke)
        }
        Tab.MAP -> {
            val path = Path().apply {
                moveTo(9f * u, 4f * u); lineTo(3f * u, 6f * u); lineTo(3f * u, 20f * u)
                lineTo(9f * u, 18f * u); lineTo(15f * u, 20f * u); lineTo(21f * u, 18f * u)
                lineTo(21f * u, 4f * u); lineTo(15f * u, 6f * u); close()
            }
            drawPath(path, color, style = stroke)
            drawLine(color, p(9f, 4f), p(9f, 18f), strokeWidth = 2f * u)
            drawLine(color, p(15f, 6f), p(15f, 20f), strokeWidth = 2f * u)
        }
        Tab.WHEEL -> {
            drawCircle(color, radius = 8f * u, center = p(12f, 12f), style = stroke)
            drawCircle(color, radius = 3f * u, center = p(12f, 12f), style = stroke)
        }
    }
}
