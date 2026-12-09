package dev.irodori.tts.ui.screens

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.AppSettings
import dev.irodori.tts.core.TagParser
import dev.irodori.tts.ui.TagCatalog
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.BottomBarScrollEffect
import dev.irodori.tts.ui.components.GlassTextArea
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.LiquidButtonState
import dev.irodori.tts.ui.components.LiquidGenerateButton
import dev.irodori.tts.ui.components.ProgressStepper
import dev.irodori.tts.ui.components.ReferenceAudioPanel
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.ui.components.SectionTitle
import dev.irodori.tts.ui.components.StyleCaptionPanel
import dev.irodori.tts.ui.components.VoiceCaptionPanel
import dev.irodori.tts.ui.components.WaveBars
import dev.irodori.tts.vm.GenerationUiState
import dev.irodori.tts.vm.GenerationViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun GenerateScreen(
    onOpenSettings: () -> Unit,
    onBottomUiVisibilityChange: (Boolean) -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    imeVisible: Boolean = false,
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

    // Ask once (persisted) at the first generation tap. Denial only hides the
    // progress/completion notifications; generation itself proceeds regardless.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val requestGenerate: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 &&
            !settings.notificationsAsked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            vm.setNotificationsAsked()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.generate()
    }
    val inlineTags = remember(ui.text.text) { TagParser.parse(ui.text.text) }
    var actionBarHeightPx by remember { mutableIntStateOf(0) }
    var actionBarVisible by remember { mutableStateOf(true) }
    val actionBarHeight = with(LocalDensity.current) { actionBarHeightPx.toDp() }
    val actionBarBottomPadding = if (imeVisible) 10.dp else bottomContentPadding + 10.dp
    val showActionBar = actionBarVisible || imeVisible || ui.isGenerating

    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    var showTagHelp by rememberSaveable { mutableStateOf(false) }
    var tagDraft by rememberSaveable { mutableStateOf("") }
    var showGlobalTagDialog by rememberSaveable { mutableStateOf(false) }
    var globalTagDraft by rememberSaveable { mutableStateOf("") }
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
    val pagerState = rememberPagerState(pageCount = { 3 })
    val pagerScope = rememberCoroutineScope()
    BottomBarScrollEffect(
        listState = listState,
        onVisibilityChange = onBottomUiVisibilityChange,
    )
    BottomBarScrollEffect(
        listState = listState,
        onVisibilityChange = { actionBarVisible = it },
        // Keep the generate bar reachable once the user reaches the end of the form.
        revealAtEnd = true,
    )

    androidx.compose.material3.Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {},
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
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 2.dp,
                    end = 16.dp,
                    // Reserve the measured action-bar height instead of a fixed guess.
                    // This keeps the last item reachable for large fonts and small screens.
                    bottom = actionBarBottomPadding + actionBarHeight + 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    EngineGlassCard(
                        engineLabel = ui.engine.label,
                        engineDetail = ui.engine.detail,
                        isStub = ui.engine.isStub,
                        packReady = ui.engine.packReady,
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

                        if (inlineTags.isNotEmpty()) {
                            SectionLabel("本文内タグ")
                            val occurrenceCounts = inlineTags.groupingBy { it.raw }.eachCount()
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                inlineTags.forEachIndexed { index, tag ->
                                    val occurrence = inlineTags.take(index + 1).count { it.raw == tag.raw }
                                    val hasDuplicate = (occurrenceCounts[tag.raw] ?: 1) > 1
                                    key(tag.start, tag.end) {
                                        GlassChip(
                                            label = if (tag.scoped) "<${tag.label}>" else "[${tag.label}]",
                                            selected = true,
                                            onClick = {},
                                            onRemove = { vm.removeInlineTag(tag) },
                                            removeContentDescription = if (hasDuplicate) {
                                                "本文内タグ ${tag.raw}（${occurrence}番目）を削除"
                                            } else {
                                                "本文内タグ ${tag.raw} を削除"
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        SectionLabel("グローバルタグ")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TagCatalog.quickTags.filterNot { it.inlineOnly }.forEach { tag ->
                                val snippet = TagParser.normalizeGlobalTag(tag.snippet) ?: tag.snippet
                                val selected = snippet in ui.globalTags
                                GlassChip(
                                    label = tag.label,
                                    selected = selected,
                                    onClick = {
                                        activeTag = tag.label
                                        vm.toggleGlobalTag(snippet)
                                    },
                                    onRemove = if (selected) {
                                        { vm.removeGlobalTag(snippet) }
                                    } else {
                                        null
                                    },
                                    removeContentDescription = "グローバルタグを削除",
                                )
                            }
                            val known = TagCatalog.quickTags
                                .filterNot { it.inlineOnly }
                                .mapNotNull { TagParser.normalizeGlobalTag(it.snippet) }
                                .toSet()
                            ui.globalTags.filterNot { it in known }.forEach { snippet ->
                                GlassChip(
                                    label = snippet,
                                    selected = true,
                                    onClick = {},
                                    onRemove = { vm.removeGlobalTag(snippet) },
                                    removeContentDescription = "グローバルタグを削除",
                                )
                            }
                            GlassChip(
                                label = "＋追加",
                                selected = false,
                                onClick = {
                                    globalTagDraft = ""
                                    showGlobalTagDialog = true
                                },
                            )
                        }

                        SectionLabel("本文内クイックタグ")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TagCatalog.quickTags.filter { it.inlineOnly }.forEach { tag ->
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

                        SectionLabel("本文内スコープタグ")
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
                    GlassCard(padding = PaddingValues(0.dp)) {
                        val tabs = remember { listOf("声質", "話し方", "参照音声") }
                        PrimaryTabRow(
                            selectedTabIndex = pagerState.currentPage,
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ) {
                            tabs.forEachIndexed { index, title ->
                                Tab(
                                    selected = pagerState.currentPage == index,
                                    onClick = {
                                        pagerScope.launch {
                                            pagerState.animateScrollToPage(index)
                                        }
                                    },
                                    text = {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (pagerState.currentPage == index) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Normal
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxWidth()
                                // Tall enough for the caption text field plus all example chips, so the
                                // panel never needs its own scroll at standard font sizes.
                                // The panels keep an internal scroll as a large-font fallback.
                                .heightIn(min = 200.dp, max = 520.dp),
                        ) { page ->
                            when (page) {
                                0 -> VoiceCaptionPanel(
                                    caption = ui.voiceCaption,
                                    onCaptionChange = vm::setVoiceCaption,
                                    referenceName = ui.reference?.displayName,
                                )

                                1 -> StyleCaptionPanel(
                                    caption = ui.styleCaption,
                                    onCaptionChange = vm::setStyleCaption,
                                )

                                else -> ReferenceAudioPanel(
                                    reference = ui.reference,
                                    referencePlaying = isPlaying &&
                                        playbackTag == GenerationViewModel.TAG_REFERENCE,
                                    isRecording = ui.isRecording,
                                    recordSeconds = ui.recordSeconds,
                                    onPickAudio = { pickAudio.launch(arrayOf("audio/*")) },
                                    onRecord = requestRecording,
                                    onStopRecording = vm::stopRecording,
                                    onTogglePreview = vm::playerToggleReference,
                                    onClear = vm::clearReference,
                                )
                            }
                        }
                    }
                }

                if (ui.isGenerating) {
                    item {
                        GlassCard {
                            ProgressStepper(progress = ui.progress, stage = ui.stage)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "生成中にアプリを離れると止まる場合があります",
                                    style = MaterialTheme.typography.bodyMedium,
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
            AnimatedVisibility(
                visible = showActionBar,
                enter = slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(180)) { it / 2 } + fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = actionBarBottomPadding),
            ) {
                GenerateActionBar(
                    settings = settings,
                    ui = ui,
                    onOpenSettings = onOpenSettings,
                    onGenerate = requestGenerate,
                    modifier = Modifier.onSizeChanged { actionBarHeightPx = it.height },
                )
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

    if (showGlobalTagDialog) {
        AlertDialog(
            onDismissRequest = { showGlobalTagDialog = false },
            title = { Text("グローバルタグを追加") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassTextField(
                        value = globalTagDraft,
                        onValueChange = { globalTagDraft = it },
                        placeholder = "calm, measured narration",
                        label = "タグ（英語推奨）",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    Text(
                        text = "本文全体に適用され、生成時に本文の先頭へ [ ] として渡されます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = globalTagDraft.trim().trim('[', ']', ' ', '　')
                        if (cleaned.isNotEmpty()) vm.addGlobalTag(cleaned)
                        globalTagDraft = ""
                        showGlobalTagDialog = false
                    },
                ) { Text("追加") }
            },
            dismissButton = {
                TextButton(onClick = { showGlobalTagDialog = false }) { Text("キャンセル") }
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
private fun GenerateActionBar(
    settings: AppSettings,
    ui: GenerationUiState,
    onOpenSettings: () -> Unit,
    onGenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        strong = true,
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (ui.isGenerating) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ui.stage.ifBlank { "準備中…" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(ui.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${settings.steps} steps ・ CFG ${settings.cfgText} / ${settings.cfgVoice} / " +
                        "${settings.cfgStyle} / ${settings.cfgTag}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenSettings) { Text("変更") }
            }
        }
        LiquidGenerateButton(
            state = when {
                ui.isGenerating -> LiquidButtonState.Generating
                ui.result != null -> LiquidButtonState.Done
                else -> LiquidButtonState.Idle
            },
            progress = ui.progress,
            enabled = ui.text.text.isNotBlank(),
            onClick = onGenerate,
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
    GlassCard {
        Row(verticalAlignment = Alignment.Top) {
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
                // Engine and model names must remain readable; never ellipsize them.
                Text(
                    text = engineLabel,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (packReady) "GGUFモデル準備済み" else "GGUFモデル未準備",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = engineDetail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassPill(text = if (isStub) "スタブ" else "Irodori", accent = !isStub)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenSettings) { Text("設定") }
        }
    }
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
