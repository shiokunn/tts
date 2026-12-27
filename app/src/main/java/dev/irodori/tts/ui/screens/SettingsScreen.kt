package dev.irodori.tts.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.BuildConfig
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.ThemeMode
import dev.irodori.tts.engine.SpeechCppNative
import dev.irodori.tts.engine.SuperDecoder
import dev.irodori.tts.engine.ZonosNative
import dev.irodori.tts.ui.components.BottomBarScrollEffect
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassDropdown
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.GlassSlider
import dev.irodori.tts.ui.components.GlassSwitch
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.vm.SettingsViewModel
import kotlin.math.roundToInt

private enum class SettingsSection {
    Model,
    Parameters,
    Engine,
    Appearance,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    bottomContentPadding: Dp = 0.dp,
    onBottomUiVisibilityChange: (Boolean) -> Unit = {},
    onAboutOpenChange: (Boolean) -> Unit = {},
    vm: SettingsViewModel = viewModel(),
) {
    val settings by vm.state.collectAsStateWithLifecycle()
    val pack by vm.packState.collectAsStateWithLifecycle()
    val engine by vm.engineStatus.collectAsStateWithLifecycle()
    val caps by vm.speechCapabilities.collectAsStateWithLifecycle()

    var seedDraft by remember(settings.randomSeed) {
        mutableStateOf(settings.seed.toString())
    }
    var stepsDraft by remember {
        mutableStateOf(if (settings.steps == 0) "" else settings.steps.toString())
    }
    var stepsFocused by remember { mutableStateOf(false) }
    LaunchedEffect(settings.steps) {
        if (!stepsFocused) {
            stepsDraft = if (settings.steps == 0) "" else settings.steps.toString()
        }
    }
    var expandedSection by rememberSaveable { mutableStateOf(SettingsSection.Model) }
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showBenchmark by remember { mutableStateOf(false) }
    var showObservation by remember { mutableStateOf(false) }
    DisposableEffect(showAbout) {
        onAboutOpenChange(showAbout)
        onDispose { onAboutOpenChange(false) }
    }
    BackHandler(enabled = showAbout) { showAbout = false }
    BackHandler(enabled = showBenchmark) { showBenchmark = false }
    BackHandler(enabled = showObservation) { showObservation = false }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) vm.importModel(uri)
    }

    val listState = rememberLazyListState()
    BottomBarScrollEffect(
        listState = listState,
        onVisibilityChange = onBottomUiVisibilityChange,
    )

    // Accordion: exactly one section expanded at a time (tapping the open header
    // is a no-op so a target section is always reachable without guessing state).
    fun selectSection(section: SettingsSection) {
        expandedSection = section
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "設定",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    GlassPill(
                        text = "v${BuildConfig.VERSION_NAME}",
                        modifier = Modifier.padding(end = 16.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 10.dp,
                end = 16.dp,
                bottom = 30.dp + bottomContentPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { SectionLabel("音声生成") }
            if (SuperDecoder.supported) item {
                val context = androidx.compose.ui.platform.LocalContext.current
                var selected by remember { mutableStateOf(SuperDecoder.mode(context)) }
                Column {
                    Text("Super Performance · Irodori デコーダー")
                    Text("次の生成から適用。w768 は内蔵モデルが必要です。Q8 は追加量子化で音質が変わる場合があります。")
                    SuperDecoder.modes.forEach { (mode, label) ->
                        androidx.compose.material3.TextButton(onClick = {
                            SuperDecoder.select(context, mode)
                            selected = mode
                        }) { Text(if (mode == selected) "$label（選択中）" else label) }
                    }
                }
            }
            item {
                SettingsAccordionSection(
                    icon = Icons.Rounded.FolderOpen,
                    title = "モデル",
                    summary = modelSummary(pack),
                    expanded = expandedSection == SettingsSection.Model,
                    onToggle = { selectSection(SettingsSection.Model) },
                ) {
                    Text(
                        text = "ファイルを取り込むか、モデル画面でダウンロードできます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PackStateView(pack)

                    val busy = pack is PackState.Importing ||
                        pack is PackState.Downloading ||
                        pack is PackState.Verifying ||
                        pack is PackState.Extracting
                    if (busy) {
                        GlassButton(
                            label = "キャンセル",
                            onClick = vm::cancelPack,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlassButton(
                                label = if (pack is PackState.Ready) "入れ替え" else "GGUFをインポート",
                                icon = Icons.Rounded.FileUpload,
                                accent = true,
                                onClick = { importLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier.weight(1f),
                            )
                            GlassButton(
                                label = "再確認",
                                icon = Icons.Rounded.Refresh,
                                onClick = vm::refreshPack,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (pack is PackState.Ready) {
                        GlassButton(
                            label = "モデルを削除",
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (pack is PackState.Failed) {
                        TextButton(onClick = vm::dismissPackError) { Text("エラーを閉じる") }
                    }
                    Text(
                        text = "端末に保存されます。\nライセンス: ${ModelPackDefaults.LICENSE}。\n複製は同意のある音声のみに。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SettingsAccordionSection(
                    icon = Icons.Rounded.Tune,
                    title = "生成パラメータ",
                    summary = if (settings.steps == 0) "Steps 自動（モデル規定）" else "Steps ${settings.steps}",
                    expanded = expandedSection == SettingsSection.Parameters,
                    onToggle = { selectSection(SettingsSection.Parameters) },
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = vm::resetParameters) { Text("初期値を適用") }
                    }

                    // Basic: Steps with synced slider + numeric input.
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "ステップ数",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = buildString {
                                        append("自動はモデル規定のステップ数を使います")
                                        val def = caps?.defaultSteps ?: -1
                                        if (def > 0) append("（このモデル: $def）")
                                        append("。大きいほど生成に時間がかかります")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            GlassTextField(
                                value = stepsDraft,
                                onValueChange = { input ->
                                    stepsDraft = input.filter { it.isDigit() }.take(2)
                                    stepsDraft.toIntOrNull()?.let { vm.setSteps(it) }
                                },
                                modifier = Modifier.width(76.dp),
                                placeholder = if (stepsDraft.isBlank()) "自動" else "",
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                onFocusChanged = { focused ->
                                    stepsFocused = focused
                                    if (!focused) {
                                        if (stepsDraft.isBlank()) {
                                            vm.setSteps(0)
                                        } else {
                                            val clamped = stepsDraft.toIntOrNull()
                                                ?.coerceIn(4, 40) ?: settings.steps
                                            vm.setSteps(clamped)
                                            stepsDraft = clamped.toString()
                                        }
                                    }
                                },
                            )
                        }
                        GlassSlider(
                            value = settings.steps.coerceAtLeast(4).toFloat(),
                            onValueChange = { vm.setSteps(it.roundToInt()) },
                            valueRange = 4f..40f,
                            steps = 35,
                            valueLabel = if (settings.steps == 0) "自動" else "${settings.steps}",
                        )
                        if (settings.steps != 0) {
                            TextButton(
                                onClick = {
                                    vm.setSteps(0)
                                    stepsDraft = ""
                                },
                            ) { Text("モデル規定（自動）に戻す") }
                        }
                    }

                    // Details: collapsed by default, expanded inside this section only.
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button, onClickLabel = "詳細設定を開閉") {
                                    detailsExpanded = !detailsExpanded
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "詳細設定",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (detailsExpanded) {
                                    Icons.Rounded.ExpandLess
                                } else {
                                    Icons.Rounded.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AnimatedVisibility(visible = detailsExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "CFGはRF系モデル専用です。MeanFlowモデル（v5）ではモデル規定が使われ、ここでの値は送信されません。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ParamSliderRow(
                                    title = "CFG: text",
                                    subtitle = cfgSubtitle(caps?.takeIf { it.infoKnown }?.takesCfgText, "本文の意味への追従度（0でオフ）"),
                                    valueText = "%.1f".format(settings.cfgText),
                                    value = settings.cfgText,
                                    range = 0f..8f,
                                    steps = 15,
                                    onValueChange = vm::setCfgText,
                                    enabled = caps?.takeIf { it.infoKnown }?.takesCfgText ?: true,
                                )
                                ParamSliderRow(
                                    title = "CFG: voice",
                                    subtitle = cfgSubtitle(
                                        caps?.takeIf { it.infoKnown }?.let { it.takesCfgSpeaker || it.takesCfgVoiceCaption },
                                        "声の特徴への追従度（0でオフ）",
                                    ),
                                    valueText = "%.1f".format(settings.cfgVoice),
                                    value = settings.cfgVoice,
                                    range = 0f..8f,
                                    steps = 15,
                                    onValueChange = vm::setCfgVoice,
                                    enabled = caps?.takeIf { it.infoKnown }
                                        ?.let { it.takesCfgSpeaker || it.takesCfgVoiceCaption } ?: true,
                                )
                                ParamSliderRow(
                                    title = "CFG: style",
                                    subtitle = cfgSubtitle(caps?.takeIf { it.infoKnown }?.takesCfgInstructions, "話し方の指示への追従度（0でオフ）"),
                                    valueText = "%.1f".format(settings.cfgStyle),
                                    value = settings.cfgStyle,
                                    range = 0f..8f,
                                    steps = 15,
                                    onValueChange = vm::setCfgStyle,
                                    enabled = caps?.takeIf { it.infoKnown }?.takesCfgInstructions ?: true,
                                )
                                ParamSliderRow(
                                    title = "CFG: tag",
                                    subtitle = cfgSubtitle(caps?.takeIf { it.infoKnown }?.takesCfgTag, "本文内タグへの追従度（0でオフ）"),
                                    valueText = "%.1f".format(settings.cfgTag),
                                    value = settings.cfgTag,
                                    range = 0f..8f,
                                    steps = 15,
                                    onValueChange = vm::setCfgTag,
                                    enabled = caps?.takeIf { it.infoKnown }?.takesCfgTag ?: true,
                                )
                                ParamSliderRow(
                                    title = "長さ倍率（duration scale）",
                                    subtitle = "1.0が標準。大きいほどゆっくり",
                                    valueText = "%.2f".format(settings.durationScale),
                                    value = settings.durationScale,
                                    range = 0.5f..2f,
                                    steps = 29,
                                    onValueChange = vm::setDurationScale,
                                )

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "シードをランダムにする",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            text = "オフにすると同じシードで再現できます",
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
                                    GlassTextField(
                                        value = seedDraft,
                                        onValueChange = { input ->
                                            val digits = input.filter { it.isDigit() }.take(10)
                                            seedDraft = digits
                                            vm.setSeed(digits.toIntOrNull() ?: 0)
                                        },
                                        label = "シード値",
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                val speechAvailable = SpeechCppNative.available
                // Stub is no longer offered as a selectable engine (it remains only
                // as an internal fallback). A persisted STUB selection is kept as-is
                // and shown in the field until the user picks another engine.
                val modes = listOf(
                    EngineMode.AUTO,
                    EngineMode.SPEECH_CPP,
                    EngineMode.ZONOS,
                    EngineMode.SYSTEM,
                )
                val zonosAvailable = ZonosNative.available
                SettingsAccordionSection(
                    icon = Icons.Rounded.GraphicEq,
                    title = "推論エンジン",
                    summary = settings.engineMode.shortLabel(),
                    expanded = expandedSection == SettingsSection.Engine,
                    onToggle = { selectSection(SettingsSection.Engine) },
                ) {
                    GlassDropdown(
                        value = settings.engineMode.dropdownLabel(speechAvailable, zonosAvailable),
                        options = modes.map { it.dropdownLabel(speechAvailable, zonosAvailable) },
                        selectedIndex = modes.indexOf(settings.engineMode),
                        disabledOptions = buildSet {
                            if (!speechAvailable) add(modes.indexOf(EngineMode.SPEECH_CPP))
                            if (!zonosAvailable) add(modes.indexOf(EngineMode.ZONOS))
                        },
                        onSelect = { vm.setEngineMode(modes[it]) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = engine.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "自動では、GGUFがあるとき speech.cpp を使います。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionLabel("表示") }
            item {
                val themes = ThemeMode.entries
                SettingsAccordionSection(
                    icon = Icons.Rounded.Palette,
                    title = "外観",
                    summary = settings.themeMode.label(),
                    expanded = expandedSection == SettingsSection.Appearance,
                    onToggle = { selectSection(SettingsSection.Appearance) },
                ) {
                    GlassDropdown(
                        value = settings.themeMode.label(),
                        options = themes.map { it.label() },
                        selectedIndex = themes.indexOf(settings.themeMode),
                        onSelect = { vm.setThemeMode(themes[it]) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = if (settings.themeMode == ThemeMode.AMOLED) {
                            "AMOLED: 背景とサーフェスを純黒に固定します。"
                        } else {
                            "Android 12 以降は壁紙の Material You カラーを使います。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionLabel("アプリ・情報") }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = "アプリについてを開く") {
                                showAbout = true
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "アプリについて",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        val readyPack = pack as? PackState.Ready
        val modelName = readyPack?.let {
            if (it.activeIsZonos) "ZONOS3-Mini" else it.modelFile?.name
        }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("モデルを削除") },
            text = {
                Text(
                    if (modelName != null) {
                        "「$modelName」を削除しますか？この操作は取り消せません。"
                    } else {
                        "現在のモデルを削除しますか？この操作は取り消せません。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deletePack()
                        showDeleteConfirm = false
                    },
                ) { Text("削除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("キャンセル") }
            },
        )
    }

    if (showAbout) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            AboutScreen(
                onBack = { showAbout = false },
                pack = pack,
                engine = engine,
                onOpenBenchmark = { showBenchmark = true },
                onOpenObservation = { showObservation = true },
                diagnosticsLogText = vm::diagnosticsLogText,
            )
        }
    }

    // DEBUG-ONLY benchmark overlay (remove with BenchmarkScreen.kt).
    if (showBenchmark) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            BenchmarkScreen(onBack = { showBenchmark = false })
        }
    }

    if (showObservation) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            ObservationScreen(onBack = { showObservation = false })
        }
    }
}

@Composable
private fun SettingsAccordionSection(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = if (expanded) "折りたたむ" else "展開する") {
                    onToggle()
                }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
            }
        }
    }
}

private fun modelSummary(pack: PackState): String = when (pack) {
    is PackState.Ready -> if (pack.activeIsZonos) {
        "ZONOS3-Mini"
    } else {
        pack.modelFile?.name ?: "準備完了"
    }
    is PackState.Importing, is PackState.Downloading -> "取り込み中…"
    is PackState.Verifying, is PackState.Extracting -> "確認中…"
    is PackState.Failed -> "エラー"
    else -> "未取り込み"
}

@Composable
private fun PackStateView(pack: PackState) {
    when (pack) {
        PackState.NotConfigured -> PackHint("モデルが取り込まれていません。")
        PackState.Idle -> PackHint("未インポートです。GGUFファイルを選んでください。")
        is PackState.Importing -> {
            LinearProgressIndicator(
                progress = { pack.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "インポート中: ${formatBytes(pack.copied)} / " +
                    (if (pack.total > 0) formatBytes(pack.total) else "不明"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is PackState.Downloading -> {
            LinearProgressIndicator(
                progress = { pack.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "${formatBytes(pack.downloaded)} / " +
                    (if (pack.total > 0) formatBytes(pack.total) else "不明") +
                    " ・ ${formatSpeed(pack.bytesPerSecond)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        is PackState.Verifying -> {
            LinearProgressIndicator(
                progress = { pack.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            PackHint("モデルを確認しています…")
        }

        is PackState.Extracting -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            PackHint("ZIPを展開しています…（${pack.entries} ファイル）")
        }

        is PackState.Ready -> {
            Text(
                text = "準備完了 ・ ${formatBytes(pack.sizeBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
            val model = pack.modelFile
            PackHint(
                if (pack.activeIsZonos) "ZONOS3-Mini" else model?.name ?: "GGUFが見つかりません",
            )
        }

        is PackState.Failed -> {
            Text(
                text = "エラー: ${friendlyPackError(pack.message)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** Plain-language mapping so verification internals stay out of the settings UI. */
private fun friendlyPackError(message: String): String = when {
    message.contains("SHA-256") ->
        "ファイルの整合性確認に失敗しました。\n別のファイルをお試しください。"
    message.contains("GGUFファイルではありません") ->
        "GGUFファイルではありませんでした。"
    message.contains("Unable to resolve host") || message.contains("Failed to connect") ->
        "ネットワークに接続できませんでした。\n接続を確認してください。"
    else -> message
}

@Composable
private fun PackHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Appends the model-support note to a CFG slider subtitle (null = unknown yet). */
private fun cfgSubtitle(takes: Boolean?, base: String): String =
    if (takes == false) "$base（このモデルでは無効）" else base

@Composable
private fun ParamSliderRow(
    title: String,
    subtitle: String? = null,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    enabled: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        GlassSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            valueLabel = valueText,
            enabled = enabled,
        )
    }
}

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "システム"
    ThemeMode.LIGHT -> "ライト"
    ThemeMode.DARK -> "ダーク"
    ThemeMode.AMOLED -> "AMOLED"
}

private fun EngineMode.label(): String = when (this) {
    EngineMode.AUTO -> "自動"
    EngineMode.SPEECH_CPP -> "speech.cpp固定"
    EngineMode.ZONOS -> "ZONOS3-Mini固定"
    EngineMode.STUB -> "端末TTS固定"
    EngineMode.SYSTEM -> "端末TTS固定"
}

private fun EngineMode.shortLabel(): String = when (this) {
    EngineMode.AUTO -> "自動"
    EngineMode.SPEECH_CPP -> "speech.cpp"
    EngineMode.ZONOS -> "ZONOS3-Mini"
    EngineMode.STUB -> "端末TTS"
    EngineMode.SYSTEM -> "端末TTS"
}

private fun EngineMode.dropdownLabel(speechAvailable: Boolean, zonosAvailable: Boolean): String =
    when {
        this == EngineMode.SPEECH_CPP && !speechAvailable -> "${label()}（利用不可）"
        this == EngineMode.ZONOS && !zonosAvailable -> "${label()}（利用不可）"
        else -> label()
    }

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.2f GB".format(bytes / 1_000_000_000f)
    bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000f)
    bytes >= 1_000L -> "%.0f KB".format(bytes / 1_000f)
    else -> "$bytes B"
}

private fun formatSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond <= 0L -> "—"
    bytesPerSecond >= 1_000_000L -> "%.1f MB/s".format(bytesPerSecond / 1_000_000f)
    else -> "%.0f KB/s".format(bytesPerSecond / 1_000f)
}
