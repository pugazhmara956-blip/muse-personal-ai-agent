package com.muse.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MuseBg = Color(0xFF070913)
val MuseSurface = Color(0xFF0E1326)
val MuseSurfaceAlt = Color(0xFF141A33)
val MuseBorder = Color(0xFF232C52)
val MuseBlue = Color(0xFF4F8CFF)
val MusePurple = Color(0xFF8B5CF6)
val MuseCyan = Color(0xFF22D3EE)
val MuseGreen = Color(0xFF22C55E)
val MuseAmber = Color(0xFFF59E0B)
val MuseRed = Color(0xFFEF4444)
val MuseText = Color(0xFFE9EDFF)
val MuseMuted = Color(0xFF8B96C2)

private val MuseDarkScheme = darkColorScheme(
    primary = MuseBlue,
    secondary = MusePurple,
    tertiary = MuseCyan,
    background = MuseBg,
    surface = MuseSurface,
    surfaceVariant = MuseSurfaceAlt,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = MuseText,
    onSurface = MuseText,
    onSurfaceVariant = MuseMuted,
    outline = MuseBorder
)

@Composable
fun MuseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MuseDarkScheme,
        content = content
    )
}
