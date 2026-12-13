package dev.irodori.tts.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.irodori.tts.ui.theme.LocalIsDarkTheme
import kotlin.math.roundToInt

/** Liquid-glass switch: glossy thumb, translucent track, animated colors. */
@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "switchThumb",
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) {
            scheme.primary.copy(alpha = 0.45f)
        } else {
            Color.White.copy(alpha = if (LocalIsDarkTheme.current) 0.08f else 0.55f)
        },
        animationSpec = androidx.compose.animation.core.tween(220),
        label = "switchTrack",
    )
    val trackBorder by animateColorAsState(
        targetValue = if (checked) {
            scheme.primary.copy(alpha = 0.65f)
        } else {
            scheme.outline.copy(alpha = 0.45f)
        },
        animationSpec = androidx.compose.animation.core.tween(220),
        label = "switchBorder",
    )

    Box(
        modifier = modifier
            .size(width = 52.dp, height = 48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interaction,
                indication = ripple(bounded = true, color = scheme.primary),
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(CircleShape)
                .background(trackColor, CircleShape)
                .border(1.dp, trackBorder, CircleShape)
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .offset(x = thumbOffset)
                    .size(24.dp)
                    .shadow(2.dp, CircleShape)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White,
                                Color.White.copy(alpha = 0.78f),
                            ),
                        ),
                        CircleShape,
                    )
                    .then(
                        if (checked) {
                            Modifier.border(
                                1.dp,
                                scheme.primary.copy(alpha = 0.4f),
                                CircleShape,
                            )
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }
}

/**
 * Custom slider with a glass thumb and an animated value bubble above it while dragging.
 * [steps] follows the Material convention: number of intermediate values between endpoints.
 */
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    valueLabel: String? = null,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val fraction = ((value - valueRange.start) /
        (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "sliderFraction",
    )
    var widthPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val bubbleWidth = 64.dp
    val bubbleWidthPx = with(density) { bubbleWidth.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .then(if (enabled) Modifier else Modifier.alpha(0.38f))
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value,
                    range = valueRange,
                    steps = steps,
                )
                if (enabled) {
                    setProgress { target ->
                        latestOnValueChange(
                            snapSliderValue(target, valueRange, steps),
                        )
                        true
                    }
                }
            }
            .pointerInput(enabled, valueRange.start, valueRange.endInclusive, steps) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    latestOnValueChange(
                        snapSliderValue(
                            valueRange.start +
                                (down.position.x / size.width) *
                                (valueRange.endInclusive - valueRange.start),
                            valueRange,
                            steps,
                        ),
                    )
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        latestOnValueChange(
                            snapSliderValue(
                                valueRange.start +
                                    (change.position.x / size.width) *
                                    (valueRange.endInclusive - valueRange.start),
                                valueRange,
                                steps,
                            ),
                        )
                    }
                    dragging = false
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val centerY = size.height / 2f
            val thumbRadius = 9.dp.toPx()
            val inset = thumbRadius + 1.dp.toPx()
            val trackWidth = (size.width - inset * 2f).coerceAtLeast(1f)
            val trackHeight = 6.dp.toPx()
            val trackColor = scheme.onSurface.copy(alpha = 0.1f)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(inset, centerY - trackHeight / 2f),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )
            clipRect(right = inset + trackWidth * animatedFraction) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(scheme.primary, scheme.tertiary),
                    ),
                    topLeft = Offset(inset, centerY - trackHeight / 2f),
                    size = Size(trackWidth, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                )
            }
            val thumbX = inset + trackWidth * animatedFraction
            drawCircle(
                color = Color.Black.copy(alpha = 0.28f),
                radius = thumbRadius + 1.dp.toPx(),
                center = Offset(thumbX, centerY + 1.5.dp.toPx()),
            )
            drawCircle(
                color = Color.White,
                radius = thumbRadius,
                center = Offset(thumbX, centerY),
            )
            drawCircle(
                color = scheme.primary,
                radius = thumbRadius,
                center = Offset(thumbX, centerY),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = scheme.primary.copy(alpha = 0.5f),
                radius = 3.dp.toPx(),
                center = Offset(thumbX, centerY),
            )
        }

        if (dragging && valueLabel != null) {
            val maxOffset = (widthPx - bubbleWidthPx).coerceAtLeast(0f)
            val bubbleOffset = (widthPx * fraction - bubbleWidthPx / 2f)
                .coerceIn(0f, maxOffset)
            Box(
                Modifier
                    .offset { IntOffset(bubbleOffset.roundToInt(), 0) }
                    .width(bubbleWidth)
                    .height(26.dp)
                    .clip(RoundedCornerShape(50))
                    .background(glassFill(strong = true))
                    .border(1.dp, glassBorder(), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                )
            }
        }
    }
}

private fun snapSliderValue(
    raw: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
): Float {
    val clamped = raw.coerceIn(range.start, range.endInclusive)
    if (steps <= 0) return clamped
    val intervals = steps + 1
    val stepSize = (range.endInclusive - range.start) / intervals
    if (stepSize <= 0f) return clamped
    val snapped = range.start + ((clamped - range.start) / stepSize).roundToInt() * stepSize
    return snapped.coerceIn(range.start, range.endInclusive)
}
