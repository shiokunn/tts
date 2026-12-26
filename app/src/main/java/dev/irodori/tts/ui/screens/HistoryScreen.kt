package dev.irodori.tts.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.HistoryEntry
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.ui.components.BottomBarScrollEffect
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onGoToGenerate: () -> Unit,
    onRestoreEntry: (HistoryEntry) -> Unit,
    onBottomUiVisibilityChange: (Boolean) -> Unit = {},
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
    val showsPause by remember(vm) {
        vm.playback.map { it.showsPause }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.showsPause)
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<HistoryEntry?>(null) }
    var menuEntry by remember { mutableStateOf<HistoryEntry?>(null) }
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    LaunchedEffect(entries.isEmpty()) {
        if (entries.isEmpty()) onBottomUiVisibilityChange(true)
    }

    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    BottomBarScrollEffect(
        listState = listState,
        onVisibilityChange = onBottomUiVisibilityChange,
    )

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
                            text = "直近100件 ・ タップで再生",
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
                            text = "生成した音声は、ここからいつでも聴き返せます。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GlassButton(
                            label = "音声を生成する",
                            icon = Icons.Rounded.AutoAwesome,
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
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 0.dp,
                    end = 16.dp,
                    bottom = 30.dp + bottomContentPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(entries, key = { it.id }) { entry ->
                    HistoryCard(
                        entry = entry,
                        playing = isPlaying && currentTag == entry.id,
                        showPause = showsPause && currentTag == entry.id,
                        current = currentTag == entry.id,
                        playback = vm.playback,
                        onPlay = { vm.togglePlayback(entry) },
                        onMore = { menuEntry = entry },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    menuEntry?.let { entry ->
        ModalBottomSheet(
            onDismissRequest = { menuEntry = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                Text(
                    text = "${formatDate(entry.createdAt)} ・ ${formatClock(entry.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(8.dp))
                HistoryMenuAction(
                    icon = if (showsPause && currentTag == entry.id) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    title = if (showsPause && currentTag == entry.id) "一時停止" else "再生",
                    subtitle = "この音声を再生します",
                    onClick = {
                        vm.togglePlayback(entry)
                        menuEntry = null
                    },
                )
                HistoryMenuAction(
                    icon = Icons.Rounded.Tune,
                    title = "パラメータを復元",
                    subtitle = "テキストとキャプションを生成画面へ戻します",
                    onClick = {
                        onRestoreEntry(entry)
                        menuEntry = null
                    },
                )
                HistoryMenuAction(
                    icon = Icons.Rounded.Save,
                    title = "WAVを保存",
                    subtitle = "Music/IrodoriTTS に書き出します",
                    onClick = {
                        vm.save(entry)
                        menuEntry = null
                    },
                )
                HistoryMenuAction(
                    icon = Icons.Rounded.Delete,
                    title = "履歴から削除",
                    subtitle = "音声ファイルもこの端末から削除します",
                    destructive = true,
                    onClick = {
                        menuEntry = null
                        pendingDelete = entry
                    },
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("履歴をすべて削除しますか？") },
            text = { Text("保存済みの音声ファイルも削除されます。\n${entries.size}件が対象です。") },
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
private fun HistoryMenuAction(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tint,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HistoryCard(
    entry: HistoryEntry,
    playing: Boolean,
    showPause: Boolean,
    current: Boolean,
    playback: kotlinx.coroutines.flow.StateFlow<PlaybackState>,
    onPlay: () -> Unit,
    onMore: () -> Unit,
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

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "再生", onClick = onPlay),
        strong = true,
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
                    GlassPill(
                        text = if (entry.isStub) {
                            "端末TTS"
                        } else {
                            entry.engineLabel.substringBefore(" (")
                        },
                    )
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
                    if (entry.globalTags.isNotEmpty()) {
                        if (isNotEmpty()) append("  /  ")
                        append(entry.globalTags.joinToString(" ") { "[$it]" })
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
            Spacer(Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        icon = if (showPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (showPause) "一時停止" else "再生",
                        onClick = onPlay,
                        active = showPause,
                    )
                    GlassIconButton(
                        icon = Icons.Rounded.MoreVert,
                        contentDescription = "その他の操作",
                        onClick = onMore,
                    )
                }
                if (current) {
                    Box(
                        Modifier
                            .padding(top = 2.dp)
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

private fun formatDate(epochMs: Long): String =
    SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date(epochMs))

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
