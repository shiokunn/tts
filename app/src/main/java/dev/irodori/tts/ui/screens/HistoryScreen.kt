package dev.irodori.tts.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.HistoryEntry
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassFab
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.MiniWaveBadge
import dev.irodori.tts.ui.components.WaveGlyph
import dev.irodori.tts.vm.HistoryViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onGoToGenerate: () -> Unit,
    onMiniPlayerVisibilityChange: (Boolean) -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    vm: HistoryViewModel = viewModel(),
) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val currentTag by remember(vm) {
        vm.playback.map { it.tag }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.tag)
    val isPlaying by remember(vm) {
        vm.playback.map { it.playing }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.playing)
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<HistoryEntry?>(null) }

    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.lastScrolledBackward }
            .distinctUntilChanged()
            .collect { (scrolling, backward) ->
                if (scrolling) onMiniPlayerVisibilityChange(backward)
            }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("履歴", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            text = "直近100件 ・ 再生と書き出し",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alpha(
                                (1f - scrollBehavior.state.collapsedFraction * 1.4f).coerceIn(0f, 1f),
                            ),
                        )
                    }
                },
                actions = {
                    if (entries.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.padding(end = 8.dp),
                        ) { Text("すべて削除") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center,
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        WaveGlyph(icon = Icons.Rounded.History)
                        Text(
                            text = "まだ履歴がありません",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "生成タブで音声を作ると、ここに並びます。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GlassButton(
                            label = "音声を生成する",
                            icon = Icons.Rounded.PlayArrow,
                            accent = true,
                            onClick = onGoToGenerate,
                        )
                    }
                }
                GlassFab(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = "生成タブへ",
                    onClick = onGoToGenerate,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(start = 16.dp, top = 0.dp, end = 16.dp, bottom = 30.dp + bottomContentPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        text = "右スワイプで再生 ・ 左スワイプで保存 / 削除",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    )
                }
                items(entries, key = { it.id }) { entry ->
                    SwipeHistoryCard(
                        entry = entry,
                        playing = isPlaying && currentTag == entry.id,
                        current = currentTag == entry.id,
                        playback = vm.playback,
                        onPlay = { vm.togglePlayback(entry) },
                        onSave = { vm.save(entry) },
                        onRequestDelete = { pendingDelete = entry },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("履歴をすべて削除しますか？") },
            text = { Text("保存済みの音声ファイルも削除されます。${entries.size}件が対象です。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.clearAll()
                        confirmClear = false
                    },
                ) { Text("削除する") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("キャンセル") }
            },
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("この履歴を削除しますか？") },
            text = {
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.delete(entry)
                        pendingDelete = null
                    },
                ) { Text("削除する") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("キャンセル") }
            },
        )
    }
}

@Composable
private fun SwipeHistoryCard(
    entry: HistoryEntry,
    playing: Boolean,
    current: Boolean,
    playback: StateFlow<PlaybackState>,
    onPlay: () -> Unit,
    onSave: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progressFlow = remember(playback, current) {
        if (current) {
            playback.map { it.progress }.distinctUntilChanged()
        } else {
            flowOf(0f)
        }
    }
    val progress by progressFlow.collectAsStateWithLifecycle(initialValue = 0f)
    val density = LocalDensity.current
    val actionWidthPx = with(density) { 150.dp.toPx() }
    val playThresholdPx = with(density) { 58.dp.toPx() }
    val maxRightPx = with(density) { 84.dp.toPx() }
    val offsetX = remember(entry.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(24.dp)

    Box(modifier.fillMaxWidth().clip(shape)) {
        // Right-side actions: revealed by swiping left.
        Row(
            modifier = Modifier.matchParentSize(),
            horizontalArrangement = Arrangement.End,
        ) {
            ActionPane(
                label = "保存",
                icon = Icons.Rounded.Save,
                brush = Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f),
                    ),
                ),
                modifier = Modifier.width(75.dp),
                onClick = {
                    scope.launch { offsetX.animateTo(0f) }
                    onSave()
                },
            )
            ActionPane(
                label = "削除",
                icon = Icons.Rounded.Delete,
                brush = Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                        MaterialTheme.colorScheme.error.copy(alpha = 0.65f),
                    ),
                ),
                modifier = Modifier.width(75.dp),
                onClick = {
                    scope.launch { offsetX.animateTo(0f) }
                    onRequestDelete()
                },
            )
        }

        // Left-side play hint: revealed by swiping right.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
                        ),
                    ),
                )
                .padding(start = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                )
                Spacer(Modifier.width(6.dp))
                Text("再生", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }

        GlassCard(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(entry.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                when {
                                    offsetX.value > playThresholdPx -> {
                                        onPlay()
                                        offsetX.animateTo(0f)
                                    }

                                    offsetX.value < -actionWidthPx / 2f -> {
                                        offsetX.animateTo(-actionWidthPx)
                                    }

                                    else -> offsetX.animateTo(0f)
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f) }
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            offsetX.snapTo(
                                (offsetX.value + dragAmount)
                                    .coerceIn(-actionWidthPx, maxRightPx),
                            )
                        }
                    }
                }
                .clickable {
                    if (offsetX.value < -12f) {
                        scope.launch { offsetX.animateTo(0f) }
                    } else {
                        onPlay()
                    }
                },
            strong = true,
            padding = PaddingValues(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MiniWaveBadge(
                    seed = entry.id.hashCode(),
                    playing = playing,
                    modifier = Modifier.size(46.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = entry.text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassPill(text = if (entry.isStub) "スタブ" else "Irodori")
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "${formatDate(entry.createdAt)} ・ ${formatClock(entry.durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val detail = buildString {
                        if (entry.voiceCaption.isNotBlank()) append("Voice: ${entry.voiceCaption}")
                        if (entry.styleCaption.isNotBlank()) {
                            if (isNotEmpty()) append("  /  ")
                            append("Style: ${entry.styleCaption}")
                        }
                        if (entry.referenceName != null) {
                            if (isNotEmpty()) append("  /  ")
                            append("参照: ${entry.referenceName}")
                        }
                    }
                    if (detail.isNotBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    GlassIconButton(
                        icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "一時停止" else "再生",
                        onClick = onPlay,
                        active = playing,
                    )
                    if (current) {
                        Box(
                            Modifier
                                .padding(top = 6.dp)
                                .width(40.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.tertiary,
                                            ),
                                        ),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPane(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    brush: Brush,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(brush)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
    }
}

private fun formatDate(epochMs: Long): String =
    SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date(epochMs))

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
