package dev.irodori.tts.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Fallback palette used below Android 12 (Material You takes over on API 31+).
// The hue family is a soft violet + mint, tuned for translucent "liquid glass" surfaces.

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFC8B8FF),
    onPrimary = Color(0xFF251456),
    primaryContainer = Color(0xFF3C2A72),
    onPrimaryContainer = Color(0xFFEAE1FF),
    inversePrimary = Color(0xFF5A43C4),
    secondary = Color(0xFF8FE7D2),
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF0E4C41),
    onSecondaryContainer = Color(0xFFB3F6E6),
    tertiary = Color(0xFFFFC7A5),
    onTertiary = Color(0xFF4D2410),
    tertiaryContainer = Color(0xFF68351C),
    onTertiaryContainer = Color(0xFFFFDCC9),
    background = Color(0xFF0A0912),
    onBackground = Color(0xFFEAE6F5),
    surface = Color(0xFF12101B),
    onSurface = Color(0xFFEAE6F5),
    surfaceVariant = Color(0xFF262232),
    onSurfaceVariant = Color(0xFFC1BACE),
    outline = Color(0xFF504960),
    outlineVariant = Color(0xFF302B3D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xFF000000),
)

internal val LightColors = lightColorScheme(
    primary = Color(0xFF5A43C4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6DEFF),
    onPrimaryContainer = Color(0xFF1D0A5A),
    inversePrimary = Color(0xFFC8B8FF),
    secondary = Color(0xFF0B6F60),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFBDF5E7),
    onSecondaryContainer = Color(0xFF00251F),
    tertiary = Color(0xFF8B4A1B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDCC9),
    onTertiaryContainer = Color(0xFF331200),
    background = Color(0xFFF7F3FF),
    onBackground = Color(0xFF1B1726),
    surface = Color(0xFFFFFBFF),
    onSurface = Color(0xFF1B1726),
    surfaceVariant = Color(0xFFE8E0F0),
    onSurfaceVariant = Color(0xFF4B4459),
    outline = Color(0xFF7C748C),
    outlineVariant = Color(0xFFD5CCE0),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    scrim = Color(0xFF000000),
)
