package dev.irodori.tts.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.ThemeMode
import dev.irodori.tts.ui.components.BottomBarScrollEffect
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.GlassSlider
import dev.irodori.tts.ui.components.GlassSwitch
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.ui.components.SectionTitle
import dev.irodori.tts.vm.SettingsViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    bottomContentPadding: Dp = 0.dp,
    onBottomUiVisibilityChange: (Boolean) -> Unit = {},
    vm: SettingsViewModel = viewModel(),
) {
    val settings by vm.state.collectAsStateWithLifecycle()
    val pack by vm.packState.collectAsStateWithLifecycle()
    val engine by vm.engineStatus.collectAsStateWithLifecycle()

    var seedDraft by remember(settings.randomSeed) {
        mutableStateOf(settings.seed.toString())
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) vm.importModel(uri)
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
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
                        Text("設定", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            text = "見た目 ・ エンジン ・ 生成パラメータ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alpha(
                                (1f - scrollBehavior.state.collapsedFraction * 1.4f).coerceIn(0f, 1f),
                            ),
                        )
                    }
                },
                actions = {
                    GlassPill(
                        text = "v0.5.0",
                        modifier = Modifier.padding(end = 16.dp),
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
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 30.dp + bottomContentPadding),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                GlassCard {
                    SectionTitle(
                        title = "外観",
                        subtitle = "Material You と AMOLED を切り替えます",
                    )
                    SectionLabel("THEME")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            GlassChip(
                                label = mode.label(),
                                selected = settings.themeMode == mode,
                                onClick = { vm.setThemeMode(mode) },
                            )
                        }
                    }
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

            item {
                GlassCard {
                    SectionTitle(
                        title = "推論エンジン",
                        subtitle = engine.label,
                        trailing = {
                            GlassPill(
                                text = if (engine.isStub) "スタブ" else "Irodori",
                                accent = !engine.isStub,
                            )
                        },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EngineMode.entries.forEach { mode ->
                            GlassChip(
                                label = mode.label(),
                                selected = settings.engineMode == mode,
                                onClick = { vm.setEngineMode(mode) },
                            )
                        }
                    }
                    Text(
                        text = engine.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "自動では GGUF があるとき speech.cpp（CPU）を使います。" +
                            "参照音声は最大120秒で話者条件に使い、未指定ならキャプションで声を指定します。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                GlassCard {
                    SectionTitle(
                        title = "モデル（GGUF）",
                        subtitle = ModelPackDefaults.PACK_LABEL,
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                    Text(
                        text = "端末に保存済みのGGUFファイルを選んで取り込みます。" +
                            "アプリから直接ダウンロードはしません。公開されている量子化（F16 / Q8_0 / Q6_K / Q5_K / Q4_K）は、サイズとSHA-256で検証します。",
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
                                label = if (pack is PackState.Ready) "モデルを入れ替え" else "GGUFをインポート",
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
                            onClick = vm::deletePack,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (pack is PackState.Failed) {
                        TextButton(onClick = vm::dismissPackError) { Text("エラーを閉じる") }
                    }
                    Text(
                        text = "初回は約1.66 GB（Q8_0）のファイルが必要です。APKには同梱しません。" +
                            "ライセンス: ${ModelPackDefaults.LICENSE}。声の複製は同意済みの音声だけに使ってください。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                GlassCard {
                    SectionTitle(
                        title = "生成パラメータ",
                        subtitle = "speech.cpp の生成に渡されます",
                        trailing = {
                            TextButton(onClick = vm::resetParameters) { Text("初期値") }
                        },
                    )
                    ParamSliderRow(
                        title = "ステップ数",
                        valueText = "${settings.steps}",
                        value = settings.steps.toFloat(),
                        range = 4f..40f,
                        steps = 35,
                        onValueChange = { vm.setSteps(it.roundToInt()) },
                    )
                    ParamSliderRow(
                        title = "CFG: text",
                        valueText = "%.1f".format(settings.cfgText),
                        value = settings.cfgText,
                        range = 0f..8f,
                        steps = 15,
                        onValueChange = vm::setCfgText,
                    )
                    ParamSliderRow(
                        title = "CFG: voice",
                        valueText = "%.1f".format(settings.cfgVoice),
                        value = settings.cfgVoice,
                        range = 0f..8f,
                        steps = 15,
                        onValueChange = vm::setCfgVoice,
                    )
                    ParamSliderRow(
                        title = "CFG: style",
                        valueText = "%.1f".format(settings.cfgStyle),
                        value = settings.cfgStyle,
                        range = 0f..8f,
                        steps = 15,
                        onValueChange = vm::setCfgStyle,
                    )
                    ParamSliderRow(
                        title = "CFG: tag",
                        valueText = "%.1f".format(settings.cfgTag),
                        value = settings.cfgTag,
                        range = 0f..8f,
                        steps = 15,
                        onValueChange = vm::setCfgTag,
                    )
                    ParamSliderRow(
                        title = "長さ倍率（duration scale）",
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

            item {
                GlassCard {
                    SectionTitle(
                        title = "このアプリについて",
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    Text(
                        text = "Irodori TTS for Android 0.5.0（Liquid Glass UI / speech.cpp CPU）",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "モデル: Aratako/Irodori-TTS-v5-Small（MIT）/ v5-Small-MF 対応予定",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "推論: speech.cpp 0.15.0（MIT）/ nyosegawa/speech.cpp",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "GGUF: sakasegawa/Irodori-TTS-v5-Small-GGUF（MIT）/ Q8_0",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "コーデック: Aratako/Semantic-DACVAE-Japanese-32dim（48 kHz, 25 fps latent）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "GGUFが未取得のときはスタブ／端末TTSにフォールバックします。" +
                            "speech.cpp のCPU推論は初回にモデル読み込みの時間がかかります。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "声の複製は本人の同意がある音声のみに使用してください。生成音声を公開する" +
                            "場合は合成音声であることを明示してください。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Liquid Glass ・ Material 3 Expressive",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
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
            PackHint("SHA-256 を検証しています…")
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
            PackHint(model?.absolutePath ?: "GGUFが見つかりません（旧ONNXパック）")
        }

        is PackState.Failed -> {
            Text(
                text = "エラー: ${pack.message}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun PackHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ParamSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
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
    EngineMode.STUB -> "スタブ固定"
    EngineMode.SYSTEM -> "端末TTS固定"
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
