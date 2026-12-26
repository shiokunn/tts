package dev.irodori.tts.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.irodori.tts.core.AppSettings
import dev.irodori.tts.core.CodecVariant
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.EngineVariantCatalog
import dev.irodori.tts.core.HardwareInfo
import dev.irodori.tts.core.IrodoriEngineVariant
import dev.irodori.tts.core.OptionAvailability
import dev.irodori.tts.engine.AndroidHardware
import dev.irodori.tts.ui.components.BottomBarScrollEffect
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassDropdown
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.GlassSlider
import dev.irodori.tts.ui.components.GlassSwitch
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
import dev.irodori.tts.ui.components.glassBorder
import dev.irodori.tts.ui.components.glassFill
import dev.irodori.tts.vm.GenerationUiState
import dev.irodori.tts.vm.GenerationViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenerationSettingsStep(
    ui: GenerationUiState,
    settings: AppSettings,
    vm: GenerationViewModel,
    playbackTag: String?,
    isPlaying: Boolean,
    showsPause: Boolean,
    bottomContentPadding: Dp,
    imeVisible: Boolean,
    onBack: () -> Unit,
    onOpenPreview: () -> Unit,
    onOpenSettings: () -> Unit,
    onGenerate: () -> Unit,
    onPickAudio: () -> Unit,
    onRecord: () -> Unit,
    onBottomUiVisibilityChange: (Boolean) -> Unit,
) {
    val hardware = remember { AndroidHardware.read() }
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(pageCount = { 3 })
    val pagerScope = rememberCoroutineScope()
    BottomBarScrollEffect(
        listState = listState,
        onVisibilityChange = onBottomUiVisibilityChange,
    )

    var actionBarHeightPx by remember { mutableIntStateOf(0) }
    val actionBarHeight = with(LocalDensity.current) { actionBarHeightPx.toDp() }
    val targetBottomPadding = if (imeVisible) 10.dp else bottomContentPadding + 10.dp
    val actionBarBottomPadding by animateDpAsState(
        targetValue = targetBottomPadding,
        animationSpec = tween(220),
        label = "step3ActionBarPadding",
    )
    var showConfigSheet by rememberSaveable { mutableStateOf(false) }
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }

    val resultHistoryId = ui.result?.historyId
    LaunchedEffect(resultHistoryId) {
        if (resultHistoryId != null) {
            val resultIndex = 3 +
                (if (ui.error != null) 1 else 0) +
                (if (ui.isGenerating) 1 else 0)
            listState.animateScrollToItem(resultIndex)
        }
    }

    val requestRecording = onRecord

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "音声生成設定",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "STEP 3 / 3 ・ 声質・話し方・参照音声 → 生成",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "タグ編集へ戻る",
                        )
                    }
                },
                actions = {
                    TextButton(onClick = onOpenPreview) { Text("確認") }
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
                    top = 12.dp,
                    end = 16.dp,
                    bottom = actionBarBottomPadding + 20.dp + actionBarHeight,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ---------------- 1. Voice / style / reference (always on top) ----------------
                item {
                    GlassCard(padding = PaddingValues(0.dp)) {
                        val tabs = remember { listOf("声質", "話し方", "参照音声") }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SectionTitle(
                                title = "声質・話し方・参照音声",
                                subtitle = ui.reference?.let { "参照音声: ${it.displayName}" }
                                    ?: "声の質感・話し方・参照音声をここで指定します",
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                tabs.forEachIndexed { index, title ->
                                    VoiceSettingsSegment(
                                        label = title,
                                        selected = pagerState.currentPage == index,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            pagerScope.launch {
                                                pagerState.animateScrollToPage(index)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxWidth()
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
                                    referenceShowPause = showsPause &&
                                        playbackTag == GenerationViewModel.TAG_REFERENCE,
                                    isRecording = ui.isRecording,
                                    recordSeconds = ui.recordSeconds,
                                    onPickAudio = onPickAudio,
                                    onRecord = requestRecording,
                                    onStopRecording = vm::stopRecording,
                                    onTogglePreview = vm::playerToggleReference,
                                    onClear = vm::clearReference,
                                )
                            }
                        }
                    }
                }

                // ---------------- 2. Generation configuration card ----------------
                item {
                    GlassCard {
                        SectionTitle(
                            title = "生成構成",
                            subtitle = "推論エンジンと Codec / Decoder を個別に選択",
                        )
                        Spacer(Modifier.height(8.dp))
                        ConfigSummaryRow(
                            label = "推論エンジン",
                            value = settings.engineVariant.label,
                            detail = settings.engineVariant.shortLabel,
                        )
                        ConfigSummaryRow(
                            label = "Codec / Decoder",
                            value = settings.codecVariant.label,
                            detail = settings.codecVariant.shortLabel,
                        )
                        ConfigSummaryRow(
                            label = "UP_Q8（実験的）",
                            value = "OFF",
                            detail = "既定 OFF",
                        )
                        Spacer(Modifier.height(8.dp))
                        GlassButton(
                            label = "構成を変更",
                            icon = Icons.Rounded.Tune,
                            onClick = { showConfigSheet = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "未実装・検証未完了の高速化構成は理由付きで無効表示されます。標準 Irodori は常に利用できます。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }

                // ---------------- 3. Text/tag summary ----------------
                item {
                    GlassCard {
                        SectionTitle(
                            title = "生成するテキスト",
                            subtitle = "STEP2のタグを適用した内容で音声生成します",
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GlassPill(text = "本文 ${ui.text.text.length} 文字")
                            GlassPill(text = "本文内タグ ${ui.placements.size}")
                            GlassPill(text = "グローバル ${ui.globalTags.size}")
                        }
                        if (ui.tagsSkipped) {
                            Text(
                                text = "「タグを使わず進む」が選択されています（配置済みタグは保持され、今回は適用しません）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        if (ui.legacyUnsupportedTags) {
                            Text(
                                text = "未対応タグは本文内にそのまま保持しています。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        GlassButton(
                            label = "最終テキストと分割プレビューを確認",
                            onClick = onOpenPreview,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                }

                // ---------------- 4. Error card ----------------
                val error = ui.error
                if (error != null) {
                    item {
                        GlassCard {
                            SectionTitle(
                                title = "生成できませんでした",
                                subtitle = "文章・タグ・音声設定は保持されています",
                            )
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            val referenceError = ui.reference != null && (
                                error.contains("参照音声") || error.contains("reference") ||
                                    error.contains("clone", ignoreCase = true) ||
                                    error.contains("音声クローン")
                                )
                            Row(
                                Modifier.padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (referenceError) {
                                    GlassButton(
                                        label = "参照音声を外して再試行",
                                        accent = true,
                                        onClick = { vm.retryWithoutReference() },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    GlassButton(
                                        label = "再試行",
                                        accent = true,
                                        onClick = onGenerate,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                GlassButton(
                                    label = "閉じる",
                                    onClick = vm::dismissError,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            TextButton(onClick = onOpenSettings) { Text("設定を確認（モデル・エンジン）") }
                        }
                    }
                }

                // ---------------- 5. Generating card ----------------
                if (ui.isGenerating) {
                    item {
                        GlassCard {
                            ProgressStepper(progress = ui.progress, stage = ui.stage)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "アプリを離れても生成を継続します（通知からキャンセルできます）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = vm::cancelGeneration) { Text("キャンセル") }
                            }
                        }
                    }
                }

                // ---------------- 6. Result card ----------------
                val result = ui.result
                if (result != null) {
                    item {
                        val resultShowPause = showsPause && playbackTag == result.historyId
                        val resultProgressFlow = remember(vm, result.historyId) {
                            vm.playback
                                .map { state ->
                                    if (state.tag == result.historyId) state.progress else 0f
                                }
                                .distinctUntilChanged()
                        }
                        val resultProgress by resultProgressFlow.collectAsStateWithLifecycle(initialValue = 0f)
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SectionTitle(
                                    title = "生成結果",
                                    subtitle = result.file.name,
                                    modifier = Modifier.weight(1f),
                                )
                                GlassPill(
                                    text = if (result.isStub) "端末TTS" else "完了",
                                    accent = !result.isStub,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "選択: ${result.selectedEngineLabel.ifBlank { "Default Irodori" }}  /  実行: ${result.engineLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Codec: ${result.codecLabel} ・ ${formatClock(result.durationMs)} ・ ${result.file.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(8.dp))
                            WaveBars(
                                seed = result.file.name.hashCode(),
                                progress = if (playbackTag == result.historyId) resultProgress else null,
                            )
                            Text(
                                text = result.text,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                Modifier.padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GlassButton(
                                    label = if (resultShowPause) "一時停止" else "再生",
                                    icon = if (resultShowPause) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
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
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }

                // ---------------- 7. Collapsible detailed settings ----------------
                item {
                    GlassCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { detailsExpanded = !detailsExpanded }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "詳細設定",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "ステップ数・CFG・長さ・シード・EngineMode",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = if (detailsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (detailsExpanded) "詳細設定を閉じる" else "詳細設定を開く",
                            )
                        }
                        AnimatedVisibility(visible = detailsExpanded) {
                            DetailedSettingsContent(
                                settings = settings,
                                vm = vm,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    }
                }
            }

            // ---------------- pinned action bar ----------------
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background,
                                ),
                            ),
                        ),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = actionBarBottomPadding),
                ) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { actionBarHeightPx = it.height },
                    strong = true,
                    padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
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
                                text = "${settings.engineVariant.label} ・ ${settings.codecVariant.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { showConfigSheet = true }) { Text("変更") }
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
            }
        }
    }

    if (showConfigSheet) {
        GenerationConfigSheet(
            settings = settings,
            hardware = hardware,
            vm = vm,
            onDismiss = { showConfigSheet = false },
        )
    }
}

@Composable
private fun ConfigSummaryRow(label: String, value: String, detail: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        GlassPill(text = detail)
    }
}

@Composable
private fun DetailedSettingsContent(
    settings: AppSettings,
    vm: GenerationViewModel,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "拡散ステップ数（0 = モデル既定）",
            style = MaterialTheme.typography.labelMedium,
        )
        GlassSlider(
            value = settings.steps.toFloat(),
            onValueChange = { vm.setSteps(it.roundToInt()) },
            valueRange = 0f..40f,
            steps = 39,
            valueLabel = if (settings.steps == 0) "モデル既定" else "${settings.steps}",
        )
        if (settings.steps != 0) {
            TextButton(onClick = { vm.setSteps(0) }) { Text("モデル既定に戻す") }
        }
        ParamSlider("CFG Text", settings.cfgText, 0f, 8f, 15) { vm.setCfgText(it) }
        ParamSlider("CFG Voice", settings.cfgVoice, 0f, 8f, 15) { vm.setCfgVoice(it) }
        ParamSlider("CFG Style", settings.cfgStyle, 0f, 8f, 15) { vm.setCfgStyle(it) }
        ParamSlider("CFG Tag", settings.cfgTag, 0f, 8f, 15) { vm.setCfgTag(it) }
        ParamSlider("長さスケール", settings.durationScale, 0.5f, 2f, 14) { vm.setDurationScale(it) }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("シードをランダムにする", style = MaterialTheme.typography.labelMedium)
                Text(
                    text = if (settings.randomSeed) "生成ごとにランダム" else "固定シード: ${settings.seed}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassSwitch(
                checked = settings.randomSeed,
                onCheckedChange = vm::setRandomSeed,
            )
        }
        if (!settings.randomSeed) {
            var seedDraft by remember(settings.seed) { mutableStateOf(settings.seed.toString()) }
            GlassTextField(
                value = seedDraft,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(10)
                    seedDraft = filtered
                    filtered.toIntOrNull()?.let(vm::setSeed)
                },
                label = "シード（整数）",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }

        Text(
            text = "バックエンド（EngineMode）",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        val modes = remember { EngineMode.entries }
        val modeLabels = remember {
            listOf(
                "自動（モデルに合わせて選択）",
                "speech.cpp 固定（Irodori）",
                "ZONOS3-Mini 固定（CrispASR）",
                "簡易エンジン固定（端末TTS）",
                "端末TTS 固定",
            )
        }
        val modeIndex = modes.indexOf(settings.engineMode).coerceAtLeast(0)
        GlassDropdown(
            value = modeLabels.getOrElse(modeIndex) { settings.engineMode.name },
            options = modeLabels,
            selectedIndex = modeIndex,
            onSelect = { index -> modes.getOrNull(index)?.let(vm::setEngineMode) },
        )
        Text(
            text = "生成構成の「推論エンジン」は speech.cpp 内のバリアント選択です。EngineMode はバックエンド全体の切替です。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassButton(
                label = "既定に戻す",
                onClick = vm::resetParameters,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                label = "設定を開く",
                onClick = onOpenSettings,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ParamSlider(
    title: String,
    value: Float,
    min: Float,
    max: Float,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            GlassPill(text = "%.2f".format(value))
        }
        GlassSlider(
            value = value,
            onValueChange = onChange,
            valueRange = min..max,
            steps = steps,
            valueLabel = "%.2f".format(value),
        )
    }
}

@Composable
private fun VoiceSettingsSegment(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(
                if (selected) {
                    Brush.linearGradient(
                        listOf(scheme.primary, scheme.tertiary.copy(alpha = 0.85f)),
                    )
                } else {
                    glassFill()
                },
                shape,
            )
            .border(
                1.dp,
                if (selected) {
                    Brush.linearGradient(
                        listOf(scheme.primary.copy(alpha = 0.6f), scheme.tertiary.copy(alpha = 0.4f)),
                    )
                } else {
                    glassBorder()
                },
                shape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GenerationConfigSheet(
    settings: AppSettings,
    hardware: HardwareInfo,
    vm: GenerationViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel("生成構成")
            Text(
                text = "推論エンジンと Codec / Decoder は独立して選択できます。利用できない構成は理由付きで無効表示されます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "検出端末: SoC ${hardware.socModel.ifBlank { "?" }} / " +
                    "CPU part ${hardware.cpuParts.joinToString(",") { "0x%x".format(it) }.ifBlank { "?" }} / " +
                    "i8mm ${if ("i8mm" in hardware.cpuFeatures) "あり" else "なし"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionLabel("推論エンジン")
            IrodoriEngineVariant.entries.forEach { variant ->
                val availability = EngineVariantCatalog.engine(
                    variant = variant,
                    hardware = hardware,
                    genericImplemented = false,
                    arrowsImplemented = false,
                    arrowsBuildSupported = false,
                )
                ConfigOptionRow(
                    title = variant.label,
                    subtitle = variant.shortLabel,
                    availability = availability,
                    selected = settings.engineVariant == variant,
                    onClick = { vm.setEngineVariant(variant) },
                )
            }

            SectionLabel("Codec / Decoder")
            CodecVariant.entries.forEach { variant ->
                val availability = EngineVariantCatalog.codec(
                    variant = variant,
                    optimizedImplemented = false,
                    codec28Compatible = false,
                    w768ModelReady = false,
                    w768Verified = false,
                    upQ8Implemented = false,
                )
                ConfigOptionRow(
                    title = variant.label,
                    subtitle = variant.shortLabel,
                    availability = availability,
                    selected = settings.codecVariant == variant,
                    onClick = { vm.setCodecVariant(variant) },
                )
            }

            val upQ8 = EngineVariantCatalog.upQ8(implemented = false, verified = false)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(glassFill(), RoundedCornerShape(14.dp))
                    .border(1.dp, glassBorder(), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "UP_Q8（実験的・独立オプション）",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "既定 OFF。${upQ8.reason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                GlassSwitch(
                    checked = settings.codecUpQ8 && upQ8.enabled,
                    enabled = false,
                    onCheckedChange = {},
                )
            }

            GlassButton(
                label = "標準構成に戻す",
                onClick = {
                    vm.setEngineVariant(IrodoriEngineVariant.DEFAULT)
                    vm.setCodecVariant(CodecVariant.ORIGINAL)
                    vm.setCodecUpQ8(false)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            GlassButton(
                label = "閉じる",
                onClick = onDismiss,
                accent = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ConfigOptionRow(
    title: String,
    subtitle: String,
    availability: OptionAvailability,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) SolidColor(scheme.primary.copy(alpha = 0.16f)) else glassFill(),
                shape,
            )
            .border(
                1.dp,
                if (selected) SolidColor(scheme.primary.copy(alpha = 0.65f)) else glassBorder(),
                shape,
            )
            .clickable(enabled = availability.enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (availability.enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.55f),
                )
                Spacer(Modifier.width(6.dp))
                GlassPill(text = subtitle)
            }
            Text(
                text = availability.reason,
                style = MaterialTheme.typography.labelSmall,
                color = if (availability.enabled) {
                    scheme.onSurfaceVariant
                } else {
                    scheme.onSurfaceVariant.copy(alpha = 0.75f)
                },
                modifier = Modifier.padding(top = 2.dp),
            )
            if (!availability.enabled) {
                Text(
                    text = "利用不可",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.error,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "選択中",
                tint = scheme.primary,
            )
        }
    }
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
