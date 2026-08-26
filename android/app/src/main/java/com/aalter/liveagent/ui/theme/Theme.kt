package com.aalter.liveagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF04121C),
    secondary = Color(0xFF818CF8),
    onSecondary = Color(0xFF0B0F1A),
    tertiary = Color(0xFFF472B6),
    onTertiary = Color(0xFF22081A),
    background = Color(0xFF0B0F1A),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF141A2A),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF1B2233),
    onSurfaceVariant = Color(0xFFA9B6CC),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF22080B)
)

@Composable
fun LiveAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
