package dev.irodori.tts.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import dev.irodori.tts.ui.theme.LocalIsDarkTheme

/**
 * Static atmospheric backdrop. Static on purpose: it sits behind several Haze blur
 * surfaces, and animating it would force those blur layers to re-render every frame.
 */
@Composable
fun AtmosphericBackground(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDarkTheme.current
    val amoled = scheme.background == Color.Black

    Canvas(modifier.fillMaxSize()) {
        if (amoled) {
            drawRect(Color.Black)
            return@Canvas
        }

        drawRect(
            Brush.verticalGradient(
                colors = listOf(
                    scheme.background,
                    scheme.surface.copy(alpha = 0.9f),
                    scheme.background,
                ),
            ),
        )

        val primaryAlpha = if (dark) 0.34f else 0.22f
        val secondaryAlpha = if (dark) 0.2f else 0.14f
        val tertiaryAlpha = if (dark) 0.16f else 0.12f

        // Upper-left violet glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    scheme.primary.copy(alpha = primaryAlpha),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.1f, size.height * 0.02f),
                radius = size.width * 1.05f,
            ),
            radius = size.width * 1.05f,
            center = Offset(size.width * 0.1f, size.height * 0.02f),
        )

        // Right-hand mint glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    scheme.secondary.copy(alpha = secondaryAlpha),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.98f, size.height * 0.26f),
                radius = size.width * 0.82f,
            ),
            radius = size.width * 0.82f,
            center = Offset(size.width * 0.98f, size.height * 0.26f),
        )

        // Warm glow near the bottom
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    scheme.tertiary.copy(alpha = tertiaryAlpha),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.42f, size.height * 0.98f),
                radius = size.width * 0.9f,
            ),
            radius = size.width * 0.9f,
            center = Offset(size.width * 0.42f, size.height * 0.98f),
        )

        drawRect(
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    scheme.background.copy(alpha = 0.35f),
                ),
                startY = size.height * 0.62f,
            ),
        )
    }
}
