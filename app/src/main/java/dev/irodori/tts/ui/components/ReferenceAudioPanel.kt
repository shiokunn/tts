package dev.irodori.tts.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.irodori.tts.vm.ReferenceAudio

/**
 * Horizontal-pager page for the optional reference clip used by voice cloning.
 */
@Composable
fun ReferenceAudioPanel(
    reference: ReferenceAudio?,
    referencePlaying: Boolean,
    referenceShowPause: Boolean = referencePlaying,
    isRecording: Boolean,
    recordSeconds: Int,
    onPickAudio: () -> Unit,
    onRecord: () -> Unit,
    onStopRecording: () -> Unit,
    onTogglePreview: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("参照音声について") },
            text = {
                Text(
                    "speech.cpp では、参照音声を話者条件（voice）として使用します。" +
                        "未指定の場合は声質キャプションで声を指定できます。" +
                        "参照音声は最大120秒まで利用でき、指定時は声質キャプションより優先されます。" +
                        "本人または使用許可を得た音声だけをお使いください。",
                )
            },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text("閉じる") }
            },
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (reference == null) "参照音声 · 未設定" else "参照音声 · 設定済み",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showHelp = true }) { Text("ヘルプ") }
        }
        Text(
            text = "任意・最大120秒。設定すると声質の指定より優先します。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            isRecording -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RecordingPulse()
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "録音中",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = formatReferenceClock(recordSeconds * 1000L),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    GlassButton(
                        label = "録音停止",
                        icon = Icons.Rounded.Stop,
                        accent = true,
                        onClick = onStopRecording,
                    )
                }
                Text(
                    text = "120秒に達すると自動で停止します。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            reference == null -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(
                    label = "ファイル選択",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = onPickAudio,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    label = "録音",
                    icon = Icons.Rounded.Mic,
                    onClick = onRecord,
                    modifier = Modifier.weight(1f),
                )
                }
            }

            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MiniWaveBadge(
                        seed = reference.file.name.hashCode(),
                        playing = referencePlaying,
                        modifier = Modifier.size(46.dp),
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = reference.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${formatReferenceClock(reference.durationMs)} ・ ${formatReferenceBytes(reference.sizeBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    GlassIconButton(
                        icon = if (referenceShowPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (referenceShowPause) "プレビューを一時停止" else "プレビューを再生",
                        onClick = onTogglePreview,
                        active = referenceShowPause,
                    )
                    Spacer(Modifier.width(6.dp))
                    GlassIconButton(
                        icon = Icons.Rounded.Clear,
                        contentDescription = "参照音声をクリア",
                        onClick = onClear,
                    )
                }
                Text(
                    text = "別の音声を使う場合は、クリアしてから選択または録音してください。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = "本人または使用許可を得た音声だけをお使いください。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecordingPulse() {
    val transition = rememberInfiniteTransition(label = "recordingPulse")
    val scale by transition.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(760, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "recordingPulseScale",
    )
    val alpha by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(760, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "recordingPulseAlpha",
    )
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(18.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .background(MaterialTheme.colorScheme.error, CircleShape),
        )
        Box(
            Modifier
                .size(9.dp)
                .background(MaterialTheme.colorScheme.error, CircleShape),
        )
    }
}

private fun formatReferenceClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatReferenceBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576f)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024f)
    else -> "$bytes B"
}
