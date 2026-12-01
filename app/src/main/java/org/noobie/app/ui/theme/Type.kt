package org.noobie.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Standard Material text styles for now.
val Typography = Typography()

// Style for live numbers. "tnum" makes every digit the same width,
// so numbers don't jiggle sideways as they change.
val NumberStyle = TextStyle(
    fontFeatureSettings = "tnum",
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.5).sp,
)
