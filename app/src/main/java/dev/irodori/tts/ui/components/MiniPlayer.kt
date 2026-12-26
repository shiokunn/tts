package dev.irodori.tts.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.ui.theme.DesignTokens
import kotlin.math.abs

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun MiniPlayer(
    state: PlaybackState,
    onToggle: () -> Unit,
    onExpand: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val item = state.item ?: return
    val scheme = MaterialTheme.colorScheme
    val hazeStyle = HazeMaterials.ultraThin(scheme.surface)
    val hazeModifier = if (hazeState != null) {
        Modifier.hazeEffect(hazeState, hazeStyle) {
            blurRadius = 22.dp
            noiseFactor = 0.05f
        }
    } else {
        Modifier
    }
    val shape = RoundedCornerShape(DesignTokens.PlayerCorner)
    val interaction = remember { MutableInteractionSource() }
    var totalX by remember { mutableFloatStateOf(0f) }
    var totalY by remember { mutableFloatStateOf(0f) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(DesignTokens.MiniPlayerHeight)
            .clip(shape)
            .then(hazeModifier)
            .background(glassFill(strong = true), shape)
            .border(1.dp, glassBorder(), shape)
            .pointerInput(item.tag) {
                detectDragGestures(
                    onDragStart = {
                        totalX = 0f
                        totalY = 0f
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        totalX += drag.x
                        totalY += drag.y
                    },
                    onDragEnd = {
                        when {
                            totalY > 80f && abs(totalY) > abs(totalX) -> onDismiss()
                            totalX > 70f && abs(totalX) > abs(totalY) -> onNext()
                            totalX < -70f && abs(totalX) > abs(totalY) -> onPrevious()
                        }
                        totalX = 0f
                        totalY = 0f
                    },
                    onDragCancel = {
                        totalX = 0f
                        totalY = 0f
                    },
                )
            }
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = scheme.primary),
                onClick = onExpand,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            scheme.primary.copy(alpha = 0.3f),
                            scheme.tertiary.copy(alpha = 0.16f),
                        ),
                    ),
                    CircleShape,
                )
                .border(1.dp, glassBorder(), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (state.playing) {
                DancingBars(
                    color = scheme.primary,
                    barCount = 3,
                    barWidth = 2.dp,
                    barHeight = 14.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.primary,
                )
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = compactTitle(item.title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${formatClock(state.positionMs)} / ${formatClock(state.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
                if (state.canSkip) {
                    Text(
                        text = " ・ ${state.queueIndex + 1}/${state.queueSize}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
        }

        MiniPlayPauseButton(showPause = state.showsPause, onToggle = onToggle)
    }
}

@Composable
private fun MiniPlayPauseButton(showPause: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true, color = scheme.primary),
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            scheme.primary.copy(alpha = 0.9f),
                            scheme.tertiary.copy(alpha = 0.75f),
                        ),
                    ),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = showPause,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(initialScale = 0.6f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(targetScale = 0.6f))
                },
                label = "miniPlayPause",
            ) { pauseVisible ->
                Icon(
                    imageVector = if (pauseVisible) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (pauseVisible) "一時停止" else "再生",
                    modifier = Modifier.size(21.dp),
                    tint = scheme.onPrimary,
                )
            }
        }
    }
}

internal fun compactTitle(title: String): String {
    val clean = title.replace(Regex("\\s+"), " ").trim()
    return if (clean.length > 15) clean.take(15) + "…" else clean
}

internal fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
