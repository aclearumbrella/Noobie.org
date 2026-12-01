package org.noobie.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// Noobie.org is always dark: easy on the eyes and readable outdoors.
private val NoobieColors = darkColorScheme(
    primary = Accent,
    onPrimary = OnAccent,
    background = Ground,
    onBackground = TextMain,
    surface = Card,
    onSurface = TextMain,
    surfaceVariant = CardRaised,
    onSurfaceVariant = TextMuted,
    outline = Border,
    error = Critical,
)

@Composable
fun NoobieTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NoobieColors,
        typography = Typography,
        content = content,
    )
}
