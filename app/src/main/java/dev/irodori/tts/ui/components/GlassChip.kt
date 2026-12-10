package dev.irodori.tts.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.irodori.tts.ui.theme.DesignTokens
import dev.irodori.tts.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch

/**
 * Custom chip with a liquid-glass fill and a radial glow that starts at the touch point.
 * [selected] drives the 1.05x scale-up and the indicator dot.
 */
@Composable
fun GlassChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onRemove: (() -> Unit)? = null,
    removeContentDescription: String = "削除",
) {
    val dark = LocalIsDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val selectedScale by animateFloatAsState(
        targetValue = if (selected) 1.05f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "chipScale",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "chipPress",
    )
    val dotAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(180),
        label = "chipDotAlpha",
    )
    val dotScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.3f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "chipDotScale",
    )

    var glowCenter by remember { mutableStateOf(Offset.Unspecified) }
    val glow = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val shape = RoundedCornerShape(DesignTokens.ChipCorner)
    val fill = if (selected) {
        Brush.linearGradient(
            listOf(
                scheme.primary.copy(alpha = if (dark) 0.32f else 0.22f),
                scheme.tertiary.copy(alpha = if (dark) 0.18f else 0.14f),
            ),
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.1f else 0.7f),
                scheme.surface.copy(alpha = if (dark) 0.22f else 0.45f),
            ),
        )
    }
    val border = if (selected) {
        Brush.horizontalGradient(
            listOf(
                scheme.primary.copy(alpha = 0.7f),
                scheme.tertiary.copy(alpha = 0.45f),
            ),
        )
    } else {
        glassBorder()
    }

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .graphicsLayer {
                scaleX = selectedScale * pressScale
                scaleY = selectedScale * pressScale
            }
            .animateContentSize()
            .clip(shape)
            .background(fill, shape)
            .border(1.dp, border, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    glowCenter = down.position
                    scope.launch {
                        glow.snapTo(0f)
                        glow.animateTo(0.42f, tween(70))
                        glow.animateTo(0f, tween(420))
                    }
                    waitForUpOrCancellation()
                }
            }
            .drawWithContent {
                drawContent()
                if (glow.value > 0.01f && glowCenter.isSpecified) {
                    val radius = size.maxDimension * 0.85f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                scheme.primary.copy(alpha = glow.value),
                                scheme.tertiary.copy(alpha = glow.value * 0.4f),
                                Color.Transparent,
                            ),
                            center = glowCenter,
                            radius = radius,
                        ),
                        radius = radius,
                        center = glowCenter,
                    )
                }
            }
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = scheme.primary),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (dotAlpha > 0.01f) {
            Box(
                Modifier
                    .size(6.dp)
                    .graphicsLayer {
                        alpha = dotAlpha
                        scaleX = dotScale
                        scaleY = dotScale
                    }
                    .background(scheme.primary, CircleShape),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) scheme.onSurface else scheme.onSurface.copy(alpha = 0.86f),
        )
        if (onRemove != null) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = removeContentDescription,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove)
                    .padding(6.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
    }
}
