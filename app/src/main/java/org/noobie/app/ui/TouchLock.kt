package org.noobie.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.noobie.app.ui.theme.Accent
import org.noobie.app.ui.theme.Border
import org.noobie.app.ui.theme.Card
import org.noobie.app.ui.theme.TextMain
import org.noobie.app.ui.theme.Track

/** How long to hold the bar to unlock. Long enough that a pocket or glove won't do it by accident. */
private const val HOLD_TO_UNLOCK_MS = 1_500

/** A simple padlock drawn in code (the app has no icon library). */
@Composable
internal fun PadlockIcon(locked: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.12f
        // Body
        val bodyTop = h * 0.45f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.12f, bodyTop),
            size = Size(w * 0.76f, h - bodyTop),
            cornerRadius = CornerRadius(w * 0.12f),
        )
        // Shackle (lifted to one side when unlocked)
        val shackleW = w * 0.48f
        val left = w * 0.26f
        val lift = if (locked) 0f else h * 0.12f
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(left, h * 0.08f - lift),
            size = Size(shackleW, shackleW),
            style = Stroke(width = stroke),
        )
        drawLine(color, Offset(left, h * 0.08f - lift + shackleW / 2), Offset(left, bodyTop - lift), stroke)
        if (locked) {
            drawLine(color, Offset(left + shackleW, h * 0.08f + shackleW / 2), Offset(left + shackleW, bodyTop), stroke)
        }
    }
}

/**
 * Covers the whole app while the touch lock is on: every touch is swallowed, so a glove, a pocket
 * or rain can't press Stop trip or change tabs. The ride numbers stay visible and keep updating
 * underneath. Hold the bar at the bottom for 1.5 s to unlock.
 */
@Composable
fun TouchLockOverlay(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    Box(
        modifier
            .fillMaxSize()
            // Catch every touch that isn't on the unlock bar. The screens are underneath this layer,
            // not inside it, so a touch that lands here never reaches them.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val shape = RoundedCornerShape(18.dp)
        Box(
            Modifier
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth()
                .height(64.dp)
                .clip(shape)
                .background(Card)
                .border(1.dp, Border, shape)
                .semantics { contentDescription = "Screen locked. Press and hold to unlock." }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            val job = scope.launch {
                                progress.snapTo(0f)
                                progress.animateTo(1f, tween(HOLD_TO_UNLOCK_MS, easing = LinearEasing))
                                onUnlock()
                            }
                            tryAwaitRelease()
                            if (progress.value < 1f) {
                                job.cancel()
                                scope.launch { progress.animateTo(0f, tween(200)) }
                            }
                        },
                    )
                },
        ) {
            // Fill grows while you hold.
            Box(
                Modifier
                    .fillMaxWidth(progress.value)
                    .height(64.dp)
                    .background(Track)
            )
            Row(
                Modifier.fillMaxSize().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                PadlockIcon(locked = progress.value < 1f, color = Accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    "Locked · hold here to unlock",
                    color = TextMain,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
