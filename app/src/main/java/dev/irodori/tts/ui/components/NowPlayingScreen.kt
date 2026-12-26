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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.ui.theme.LocalIsDarkTheme
import kotlin.math.abs

@Composable
fun NowPlayingScreen(
    state: PlaybackState,
    onClose: () -> Unit,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = state.item ?: return
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDarkTheme.current
    val seed = item.tag.hashCode()
    val hue = (((seed ushr 8) % 360) + 360) % 360
    val accent = Color.hsl(
        hue = hue.toFloat(),
        saturation = 0.5f,
        lightness = if (dark) 0.68f else 0.42f,
    )
    val accent2 = Color.hsl(
        hue = ((hue + 72) % 360).toFloat(),
        saturation = 0.48f,
        lightness = if (dark) 0.4f else 0.58f,
    )
    var confirmDelete by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val textScroll = rememberScrollState()
    val contentScroll = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            // Opaque base keeps the tab/history content from bleeding through the
            // translucent accent gradient while Now Playing is open.
            .background(scheme.background)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (dark) 0.5f else 0.32f),
                        accent2.copy(alpha = if (dark) 0.22f else 0.18f),
                        scheme.background,
                    ),
                ),
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(size.width * 0.82f, size.height * 0.08f),
                    radius = size.width * 0.8f,
                ),
                radius = size.width * 0.8f,
                center = Offset(size.width * 0.82f, size.height * 0.08f),
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp),
        ) {
            val discSize = minOf(maxWidth * 0.78f, 290.dp)
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "プレイヤーを閉じる",
                        onClick = onClose,
                    )
                    Spacer(Modifier.weight(1f))
                    GlassIconButton(
                        icon = Icons.Rounded.Save,
                        contentDescription = "WAVを保存",
                        onClick = onSave,
                    )
                    Box {
                        GlassIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = "その他の操作",
                            onClick = { menuOpen = true },
                        )
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("履歴から削除") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(scheme.onSurface.copy(alpha = 0.24f)),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(contentScroll),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        var dragTotal by remember { mutableFloatStateOf(0f) }
                        Box(
                            modifier = Modifier
                                .size(discSize)
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onVerticalDrag = { change, amount ->
                                            change.consume()
                                            dragTotal += amount
                                        },
                                        onDragEnd = {
                                            if (dragTotal > 90f) onClose()
                                            dragTotal = 0f
                                        },
                                        onDragCancel = { dragTotal = 0f },
                                    )
                                },
                        ) {
                            CircularWaveform(
                                seed = seed,
                                playing = state.playing,
                                modifier = Modifier.fillMaxSize(),
                                color = accent,
                            )
                            if (state.canSkip) {
                                GlassPill(
                                    text = "${state.queueIndex + 1} / ${state.queueSize}",
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                            }
                        }
                    }

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 132.dp)
                            .verticalScroll(textScroll),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${item.subtitle} ・ ${formatClock(state.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(10.dp))
                    WaveSeekBar(
                        progress = state.progress,
                        onSeek = { fraction ->
                            if (state.durationMs > 0) onSeek((fraction * state.durationMs).toLong())
                        },
                        playing = state.playing,
                        accent = accent,
                        semanticsLabel = "再生位置 ${formatClock(state.positionMs)} / ${formatClock(state.durationMs)}",
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = formatClock(state.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatClock(state.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SkipButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "前へ",
                            enabled = state.canSkip,
                            onClick = onPrevious,
                        )
                        LargePlayButton(showPause = state.showsPause, onToggle = onToggle)
                        SkipButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "次へ",
                            enabled = state.canSkip,
                            onClick = onNext,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("この音声を削除しますか？") },
            text = { Text("履歴からも削除され、音声ファイルも端末から消えます。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                ) { Text("削除する") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("キャンセル") }
            },
        )
    }
}

@Composable
private fun SkipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    GlassIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = Modifier
            .size(54.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f },
        active = enabled,
    )
}

@Composable
private fun LargePlayButton(showPause: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(78.dp)
            .pressScale(interaction, 0.94f)
            .shadow(
                elevation = 22.dp,
                shape = CircleShape,
                clip = false,
                spotColor = scheme.primary.copy(alpha = 0.55f),
                ambientColor = scheme.primary.copy(alpha = 0.35f),
            )
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.primary,
                        scheme.tertiary.copy(alpha = 0.9f),
                    ),
                ),
                CircleShape,
            )
            .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true, color = scheme.onPrimary),
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = showPause,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.6f)) togetherWith
                    (fadeOut(tween(140)) + scaleOut(targetScale = 0.6f))
            },
            label = "largePlayPause",
        ) { pauseVisible ->
            Icon(
                imageVector = if (pauseVisible) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (pauseVisible) "一時停止" else "再生",
                modifier = Modifier.size(36.dp),
                tint = scheme.onPrimary,
            )
        }
    }
}
