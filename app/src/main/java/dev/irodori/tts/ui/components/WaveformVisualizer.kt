package dev.irodori.tts.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.irodori.tts.ui.theme.LocalIsDarkTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Three bars used inside the generate button and mini player while audio is active. */
@Composable
fun DancingBars(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    barCount: Int = 3,
    barWidth: Dp = 2.5.dp,
    barHeight: Dp = 13.dp,
) {
    val motionEnabled = ValueAnimator.areAnimatorsEnabled()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(barCount) { index ->
            val height = if (motionEnabled) {
                val transition = rememberInfiniteTransition(label = "dancingBars$index")
                val value by transition.animateFloat(
                    initialValue = 0.3f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = 420 + index * 90,
                            easing = FastOutSlowInEasing,
                        ),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "dancingBar$index",
                )
                value
            } else {
                0.7f
            }
            Box(
                Modifier
                    .width(barWidth)
                    .height(barHeight)
                    .graphicsLayer { scaleY = height }
                    .background(color.copy(alpha = 0.92f), RoundedCornerShape(50)),
            )
        }
    }
}

/**
 * Decorative waveform. The real engine can later pass a real amplitude envelope; the
 * deterministic seed keeps each result visually stable while scrolling.
 */
@Composable
fun WaveBars(
    modifier: Modifier = Modifier,
    seed: Int = 0,
    color: Color = MaterialTheme.colorScheme.primary,
    progress: Float? = null,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress ?: 1f,
        animationSpec = tween(300),
        label = "waveProgress",
    )
    Canvas(modifier = modifier.fillMaxWidth().height(52.dp)) {
        val bars = 58
        val gap = 2.dp.toPx()
        val barWidth = (size.width - gap * (bars - 1)) / bars
        val random = Random(seed)
        val heights = FloatArray(bars) { index ->
            val envelope = sin(PI * index / bars).toFloat()
            0.14f + 0.86f * envelope * (0.28f + random.nextFloat() * 0.72f)
        }
        val playedUntil = (bars * animatedProgress).toInt()
        heights.forEachIndexed { index, fraction ->
            val barHeight = fraction * size.height
            val active = progress == null || index <= playedUntil
            drawRoundRect(
                color = if (active) {
                    color.copy(alpha = 0.35f + fraction * 0.55f)
                } else {
                    color.copy(alpha = 0.16f)
                },
                topLeft = Offset(index * (barWidth + gap), (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

/** Compact circular waveform used as the artwork thumbnail in history rows. */
@Composable
fun MiniWaveBadge(
    seed: Int,
    playing: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    // Do not run a frame clock while paused or when the system asks for reduced motion.
    val motionEnabled = ValueAnimator.areAnimatorsEnabled()
    val phase = if (playing && motionEnabled) {
        val transition = rememberInfiniteTransition(label = "miniWave")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "miniWavePhase",
        )
        value
    } else {
        0f
    }
    val random = remember(seed) { Random(seed) }
    val base = remember(seed) { List(11) { 0.25f + random.nextFloat() * 0.75f } }
    val dark = LocalIsDarkTheme.current
    Box(
        modifier = modifier
            .size(46.dp)
            .background(
                Brush.linearGradient(
                    listOf(
                        color.copy(alpha = if (dark) 0.28f else 0.2f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                    ),
                ),
                CircleShape,
            )
            .then(
                Modifier.background(
                    Color.White.copy(alpha = if (dark) 0.05f else 0.3f),
                    CircleShape,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp)) {
            val count = base.size
            val gap = 2.dp.toPx()
            val barWidth = (size.width - gap * (count - 1)) / count
            base.forEachIndexed { index, value ->
                val wobble = if (playing) {
                    0.55f + 0.45f * sin(phase * 2f + index * 0.7f)
                } else {
                    0.55f + 0.25f * value
                }
                val h = size.height * (0.2f + value * 0.8f) * wobble
                drawRoundRect(
                    color = color.copy(alpha = 0.55f + value * 0.4f),
                    topLeft = Offset(index * (barWidth + gap), (size.height - h) / 2f),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
            }
        }
    }
}

/**
 * Big circular visualizer for the Now Playing screen: a ring of radial bars driven by a
 * deterministic seed, with a soft glass disc in the middle.
 */
@Composable
fun CircularWaveform(
    seed: Int,
    playing: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val motionEnabled = ValueAnimator.areAnimatorsEnabled()
    val (phase, breathe) = if (playing && motionEnabled) {
        val transition = rememberInfiniteTransition(label = "circularWave")
        val phaseValue by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "circularPhase",
        )
        val breatheValue by transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 1.1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "circularBreathe",
        )
        phaseValue to breatheValue
    } else {
        0f to 1f
    }
    val random = remember(seed) { Random(seed) }
    val heights = remember(seed) { List(72) { 0.22f + random.nextFloat() * 0.78f } }
    val tertiary = MaterialTheme.colorScheme.tertiary

    Canvas(modifier = modifier) {
        val center = this.center
        val minSide = size.minDimension
        val baseRadius = minSide * 0.27f
        val maxLength = minSide * 0.14f
        val effectivePhase = if (playing) phase else 0f
        val amplitude = if (playing) breathe else 1f

        // Halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    color.copy(alpha = 0.24f),
                    tertiary.copy(alpha = 0.1f),
                    Color.Transparent,
                ),
                center = center,
                radius = baseRadius * 1.7f,
            ),
            radius = baseRadius * 1.7f,
            center = center,
        )

        heights.forEachIndexed { index, value ->
            val angle = (index.toFloat() / heights.size) * 2f * PI.toFloat() +
                effectivePhase * 0.18f
            val envelope = 0.55f + 0.45f * sin(effectivePhase * 1.6f + index * 0.42f)
            val length = maxLength * value * envelope * amplitude
            val direction = Offset(cos(angle), sin(angle))
            val start = center + direction * baseRadius
            val end = center + direction * (baseRadius + length)
            drawLine(
                color = color.copy(alpha = 0.3f + value * 0.55f),
                start = start,
                end = end,
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Inner glass disc
        drawCircle(
            brush = Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.16f),
                    color.copy(alpha = 0.08f),
                ),
                start = Offset(center.x - baseRadius, center.y - baseRadius),
                end = Offset(center.x + baseRadius, center.y + baseRadius),
            ),
            radius = baseRadius * 0.94f,
            center = center,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.18f),
            radius = baseRadius * 0.94f,
            center = center,
            style = Stroke(1.dp.toPx()),
        )
    }
}

/**
 * Now Playing seek bar with a wavy track. The wave phase drifts while playing so the
 * control reads as audio rather than a stock Material slider.
 */
@Composable
fun WaveSeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    playing: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary,
    semanticsLabel: String = "再生位置",
) {
    val motionEnabled = ValueAnimator.areAnimatorsEnabled()
    val phase = if (playing && motionEnabled) {
        val transition = rememberInfiniteTransition(label = "seekWave")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "seekPhase",
        )
        value
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(180),
        label = "seekProgress",
    )
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    val tertiary = MaterialTheme.colorScheme.tertiary
    val latestOnSeek by rememberUpdatedState(onSeek)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                contentDescription = semanticsLabel
                progressBarRangeInfo = ProgressBarRangeInfo(animatedProgress, 0f..1f)
                stateDescription = "${(animatedProgress * 100).toInt()}パーセント"
                setProgress { target ->
                    latestOnSeek(target.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    latestOnSeek((down.position.x / size.width).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        latestOnSeek((change.position.x / size.width).coerceIn(0f, 1f))
                    }
                }
            },
    ) {
        val centerY = size.height / 2f
        val amplitude = 4.dp.toPx()
        val inset = 9.dp.toPx()
        val trackWidth = (size.width - inset * 2f).coerceAtLeast(1f)
        val currentPhase = if (playing) phase else 0f
        val path = Path().apply {
            var x = 0f
            while (x <= trackWidth) {
                val envelope = 0.55f + 0.45f * sin(x / trackWidth * PI.toFloat() * 2f)
                val y = centerY + sin(x / trackWidth * 23f + currentPhase) * amplitude * envelope
                if (x == 0f) moveTo(inset + x, y) else lineTo(inset + x, y)
                x += 2f
            }
        }
        drawPath(path = path, color = trackColor, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        clipRect(right = inset + trackWidth * animatedProgress) {
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(
                    listOf(accent, tertiary),
                ),
                style = Stroke(4.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        val thumbX = inset + trackWidth * animatedProgress
        drawCircle(
            color = Color.Black.copy(alpha = 0.25f),
            radius = 9.dp.toPx(),
            center = Offset(thumbX, centerY + 1.dp.toPx()),
        )
        drawCircle(
            color = accent,
            radius = 8.dp.toPx(),
            center = Offset(thumbX, centerY),
        )
        drawCircle(
            color = Color.White,
            radius = 3.5.dp.toPx(),
            center = Offset(thumbX, centerY),
        )
    }
}

/** Decorative audio glyph for empty states. */
@Composable
fun WaveGlyph(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier
            .size(82.dp)
            .background(
                Brush.radialGradient(
                    listOf(
                        tint.copy(alpha = 0.24f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.08f),
                        Color.Transparent,
                    ),
                ),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(42.dp),
            tint = tint,
        )
    }
}
