package dev.irodori.tts.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFF8FB6FF),
    onPrimary = Color(0xFF0A1424),
    primaryContainer = Color(0xFF1D3A66),
    onPrimaryContainer = Color(0xFFD9E6FF),
    secondary = Color(0xFFE9B45C),
    onSecondary = Color(0xFF201400),
    secondaryContainer = Color(0xFF43320F),
    onSecondaryContainer = Color(0xFFFFE6B8),
    tertiary = Color(0xFF8FD9C0),
    background = Color(0xFF0E1014),
    onBackground = Color(0xFFE8EAF0),
    surface = Color(0xFF15181E),
    onSurface = Color(0xFFE8EAF0),
    surfaceVariant = Color(0xFF22262F),
    onSurfaceVariant = Color(0xFFB9BFCC),
    outline = Color(0xFF3A4050),
    outlineVariant = Color(0xFF2A2F3A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF450A06),
)

@Composable
fun IrodoriTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
