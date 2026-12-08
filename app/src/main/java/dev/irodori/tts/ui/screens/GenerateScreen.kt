package dev.irodori.tts.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.PackState
import dev.irodori.tts.ui.TagCatalog
import dev.irodori.tts.ui.components.DancingBars
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.GlassTextArea
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.LiquidButtonState
import dev.irodori.tts.ui.components.LiquidGenerateButton
import dev.irodori.tts.ui.components.MiniWaveBadge
import dev.irodori.tts.ui.components.ProgressStepper
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.ui.components.SectionTitle
import dev.irodori.tts.ui.components.WaveBars
import dev.irodori.tts.vm.GenerationViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenerateScreen(
    onOpenSettings: () -> Unit,
    onMiniPlayerVisibilityChange: (Boolean) -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    vm: GenerationViewModel = viewModel(),
) {
    val context = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val playbackTag by remember(vm) {
        vm.playback.map { it.tag }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.tag)
    val isPlaying by remember(vm) {
        vm.playback.map { it.playing }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.playing)
    val settings by vm.settingsState.collectAsStateWithLifecycle()
    val pack by vm.packState.collectAsStateWithLifecycle()

    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    var showTagHelp by rememberSaveable { mutableStateOf(false) }
    var tagDraft by rememberSaveable { mutableStateOf("") }
    var activeTag by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activeTag) {
        if (activeTag != null) {
            delay(420)
            activeTag = null
        }
    }

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.attachReference(uri)
    }
    val recordPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.startRecording() else vm.onRecordPermissionDenied()
    }
    val requestRecording: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.startRecording() else recordPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.lastScrolledBackward }
            .distinctUntilChanged()
            .collect { (scrolling, backward) ->
                if (scrolling) onMiniPlayerVisibilityChange(backward)
            }
    }

    androidx.compose.material3.Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("音声生成", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            text = "Irodori-TTS v5 ・ 音声を作る",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alpha(
                                (1f - scrollBehavior.state.collapsedFraction * 1.4f).coerceIn(0f, 1f),
                            ),
                        )
                    }
                },
                actions = {
                    GlassIconButton(
                        icon = Icons.Rounded.Tune,
                        contentDescription = "設定を開く",
                        onClick = onOpenSettings,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 2.dp,
                end = 16.dp,
                bottom = 30.dp + bottomContentPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                EngineGlassCard(
                    engineLabel = ui.engine.label,
                    engineDetail = ui.engine.detail,
                    isStub = ui.engine.isStub,
                    packReady = pack is PackState.Ready,
                    onOpenSettings = onOpenSettings,
                )
            }

            item {
                GlassCard {
                    SectionLabel("TEXT")
                    GlassTextArea(
                        value = ui.text,
                        onValueChange = vm::onTextChange,
                        onFocusChanged = vm::setTextFieldFocused,
                        minLines = 5,
                        maxLines = 10,
                        placeholder = "こんにちは。今日はいい天気ですね。",
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${ui.text.text.length} 文字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showTagHelp = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("タグの書き方")
                        }
                    }

                    SectionLabel("QUICK TAGS")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TagCatalog.quickTags.forEach { tag ->
                            GlassChip(
                                label = tag.label,
                                selected = activeTag == tag.label,
                                onClick = {
                                    activeTag = tag.label
                                    vm.insertTagSnippet(tag.snippet)
                                },
                            )
                        }
                    }

                    SectionLabel("SCOPE TAGS")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TagCatalog.scopedTags.forEach { tag ->
                            GlassChip(
                                label = tag.label,
                                selected = activeTag == tag.label,
                                onClick = {
                                    activeTag = tag.label
                                    vm.insertScopedTag(tag.snippet, tag.closing ?: "")
                                },
                            )
                        }
                    }

                    GlassButton(
                        label = "自由タグを挿入",
                        icon = Icons.Rounded.Add,
                        onClick = { showTagDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                CaptionGlassCard(
                    title = "Voice Caption",
                    subtitle = "声の質感を自由記述（任意）",
                    value = ui.voiceCaption,
                    placeholder = "落ち着いた低めの声の男性",
                    examples = TagCatalog.voiceExamples,
                    onValueChange = vm::setVoiceCaption,
                )
            }

            item {
                CaptionGlassCard(
                    title = "Style Caption",
                    subtitle = "話し方・感情・速さを自由記述（任意）",
                    value = ui.styleCaption,
                    placeholder = "穏やかに、ゆっくりと話す",
                    examples = TagCatalog.styleExamples,
                    onValueChange = vm::setStyleCaption,
                    footer = null,
                )
            }

            item {
                ReferenceGlassCard(
                    ui = ui,
                    referencePlaying = isPlaying &&
                        playbackTag == GenerationViewModel.TAG_REFERENCE,
                    onPickAudio = { pickAudio.launch(arrayOf("audio/*")) },
                    onRecord = requestRecording,
                    onStopRecording = vm::stopRecording,
                    onTogglePreview = vm::playerToggleReference,
                    onClear = vm::clearReference,
                )
            }

            item {
                GlassCard {
                    SectionTitle(
                        title = "生成",
                        subtitle = "${settings.steps} steps ・ CFG ${settings.cfgText} / ${settings.cfgVoice} / " +
                            "${settings.cfgStyle} / ${settings.cfgTag}",
                        trailing = {
                            TextButton(onClick = onOpenSettings) { Text("変更") }
                        },
                    )
                    LiquidGenerateButton(
                        state = when {
                            ui.isGenerating -> LiquidButtonState.Generating
                            ui.result != null -> LiquidButtonState.Done
                            else -> LiquidButtonState.Idle
                        },
                        progress = ui.progress,
                        enabled = ui.text.text.isNotBlank(),
                        onClick = vm::generate,
                    )
                    if (ui.isGenerating) {
                        ProgressStepper(progress = ui.progress, stage = ui.stage)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "生成中にアプリを離れると止まる場合があります",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = vm::cancelGeneration) { Text("キャンセル") }
                        }
                    }
                }
            }

            val result = ui.result
            if (result != null) {
                item {
                    val resultPlaying = isPlaying && playbackTag == result.historyId
                    val resultProgressFlow = remember(vm, result.historyId) {
                        vm.playback
                            .map { state ->
                                if (state.tag == result.historyId) state.progress else 0f
                            }
                            .distinctUntilChanged()
                    }
                    val resultProgress by resultProgressFlow.collectAsStateWithLifecycle(
                        initialValue = 0f,
                    )
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle(
                                title = "生成結果",
                                subtitle = result.engineLabel,
                                modifier = Modifier.weight(1f),
                            )
                            GlassPill(
                                text = if (result.isStub) "スタブ" else "Irodori",
                                accent = !result.isStub,
                            )
                        }
                        WaveBars(
                            seed = result.file.name.hashCode(),
                            progress = if (playbackTag == result.historyId) {
                                resultProgress
                            } else {
                                null
                            },
                        )
                        Text(
                            text = result.text,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${formatClock(result.durationMs)} ・ ${result.file.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(
                                label = if (resultPlaying) "一時停止" else "再生",
                                icon = if (resultPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                accent = true,
                                onClick = vm::toggleResultPlayback,
                                modifier = Modifier.weight(1f),
                            )
                            GlassButton(
                                label = "WAVを保存",
                                onClick = vm::saveResult,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        result.notes.forEach { note ->
                            Text(
                                text = "・$note",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTagDialog) {
        AlertDialog(
            onDismissRequest = { showTagDialog = false },
            title = { Text("自由タグを挿入") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassTextField(
                        value = tagDraft,
                        onValueChange = { tagDraft = it },
                        placeholder = "soft breathy giggle",
                        label = "タグ（英語推奨）",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagCatalog.freeTagSuggestions.forEach { suggestion ->
                            GlassChip(
                                label = suggestion,
                                selected = tagDraft == suggestion,
                                onClick = { tagDraft = suggestion },
                            )
                        }
                    }
                    Text(
                        text = "角括弧 [ ] は自動で付きます。現在のカーソル位置に挿入します。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = tagDraft.trim().trim('[', ']', ' ', '　')
                        if (cleaned.isNotEmpty()) vm.insertTagSnippet("[$cleaned]")
                        tagDraft = ""
                        showTagDialog = false
                    },
                ) { Text("挿入") }
            },
            dismissButton = {
                TextButton(onClick = { showTagDialog = false }) { Text("キャンセル") }
            },
        )
    }

    if (showTagHelp) {
        AlertDialog(
            onDismissRequest = { showTagHelp = false },
            title = { Text("タグの書き方") },
            text = {
                Text(
                    text = TagCatalog.TAG_HELP.trimIndent(),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showTagHelp = false }) { Text("閉じる") }
            },
        )
    }
}

@Composable
private fun EngineGlassCard(
    engineLabel: String,
    engineDetail: String,
    isStub: Boolean,
    packReady: Boolean,
    onOpenSettings: () -> Unit,
) {
    GlassCard(padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                            ),
                        ),
                        CircleShape,
                    )
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = engineLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (packReady) "モデルパック準備済み" else "モデルパック未準備",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassPill(text = if (isStub) "スタブ" else "Irodori", accent = !isStub)
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onOpenSettings) { Text("設定") }
        }
        Text(
            text = engineDetail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptionGlassCard(
    title: String,
    subtitle: String,
    value: String,
    placeholder: String,
    examples: List<String>,
    onValueChange: (String) -> Unit,
    footer: String? = "参照音声とVoice Captionは同時に指定できません。",
) {
    GlassCard {
        SectionTitle(title = title, subtitle = subtitle)
        GlassTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            singleLine = false,
            minLines = 2,
            maxLines = 4,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            examples.forEach { example ->
                GlassChip(
                    label = example,
                    selected = value == example,
                    onClick = { onValueChange(example) },
                )
            }
        }
        if (footer != null) {
            Text(
                text = footer,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReferenceGlassCard(
    ui: dev.irodori.tts.vm.GenerationUiState,
    referencePlaying: Boolean,
    onPickAudio: () -> Unit,
    onRecord: () -> Unit,
    onStopRecording: () -> Unit,
    onTogglePreview: () -> Unit,
    onClear: () -> Unit,
) {
    GlassCard {
        SectionTitle(
            title = "参照音声（ボイスクローン）",
            subtitle = "任意・最大120秒。声を参照音声から決めます。",
        )
        val reference = ui.reference
        when {
            ui.isRecording -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RecordingPulse()
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "録音中",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = formatClock(ui.recordSeconds * 1000L),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    GlassButton(
                        label = "停止",
                        icon = Icons.Rounded.Stop,
                        accent = true,
                        onClick = onStopRecording,
                    )
                }
                Text(
                    text = "120秒に達すると自動で停止します。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            reference == null -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        label = "ファイルを選択",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onPickAudio,
                        modifier = Modifier.weight(1f),
                    )
                    GlassButton(
                        label = "録音する",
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
                            text = "${formatClock(reference.durationMs)} ・ ${formatBytes(reference.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    GlassIconButton(
                        icon = if (referencePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (referencePlaying) "一時停止" else "プレビュー再生",
                        onClick = onTogglePreview,
                        active = referencePlaying,
                    )
                    Spacer(Modifier.width(6.dp))
                    GlassIconButton(
                        icon = Icons.Rounded.Clear,
                        contentDescription = "参照音声をクリア",
                        onClick = onClear,
                    )
                }
            }
        }
        Text(
            text = "参照音声はスタブではまだ使われません。ONNX接続時に参照音声エンコーダへ渡します。",
            style = MaterialTheme.typography.labelSmall,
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

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576f)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024f)
    else -> "$bytes B"
}
