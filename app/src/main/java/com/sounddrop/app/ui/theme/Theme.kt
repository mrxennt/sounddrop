package com.sounddrop.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SoundDropColors = darkColorScheme(
    primary = Color(0xFFFF3B6B),
    onPrimary = Color(0xFF2B0009),
    primaryContainer = Color(0xFF4A0E1F),
    onPrimaryContainer = Color(0xFFFFD9E1),
    secondary = Color(0xFF3DE0D0),
    onSecondary = Color(0xFF00201C),
    secondaryContainer = Color(0xFF063832),
    onSecondaryContainer = Color(0xFFB9FFF6),
    background = Color(0xFF0A0A0F),
    onBackground = Color(0xFFF3F0F5),
    surface = Color(0xFF121219),
    onSurface = Color(0xFFF3F0F5),
    surfaceVariant = Color(0xFF1C1C26),
    onSurfaceVariant = Color(0xFFAFAABA),
    outline = Color(0xFF3A3743),
    error = Color(0xFFFF7A8A),
    onError = Color(0xFF2B0009)
)

@Composable
fun SoundDropTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SoundDropColors,
        content = content
    )
}
