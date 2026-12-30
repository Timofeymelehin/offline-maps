package com.offlinemaps.phone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ForestGreen = Color(0xFF1B5E20)
private val SignalAmber = Color(0xFFFFB300)
private val TrackOrange = Color(0xFFFF6D00)
private val DarkBg = Color(0xFF0E1410)
private val DarkSurface = Color(0xFF17201A)

private val LightColors = lightColorScheme(
    primary = ForestGreen,
    secondary = TrackOrange,
    tertiary = SignalAmber,
    background = Color(0xFFF4F7F4),
    surface = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF66BB6A),
    secondary = TrackOrange,
    tertiary = SignalAmber,
    background = DarkBg,
    surface = DarkSurface
)

@Composable
fun OfflineMapsTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
