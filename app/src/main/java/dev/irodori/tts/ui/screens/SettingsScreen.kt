package dev.irodori.tts.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.core.PackState
import dev.irodori.tts.ui.components.HintText
import dev.irodori.tts.ui.components.ScreenHeader
import dev.irodori.tts.ui.components.SectionCard
import dev.irodori.tts.ui.components.StatusBadge
import dev.irodori.tts.vm.SettingsViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: SettingsViewModel = viewModel()) {
    val settings by vm.state.collectAsStateWithLifecycle()
    val pack by vm.packState.collectAsStateWithLifecycle()
    val engine by vm.engineStatus.collectAsStateWithLifecycle()

    var urlDraft by remember(settings.packUrl) { mutableStateOf(settings.packUrl) }
    var shaDraft by remember(settings.packSha256) { mutableStateOf(settings.packSha256) }
    var seedDraft by remember(settings.seed, settings.randomSeed) {
        mutableStateOf(settings.seed.toString())
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader("設定", "推論エンジン・モデルパック・生成パラメータ") }

        item {
            SectionCard(
                title = "推論エンジン",
                trailing = { StatusBadge(text = "スタブ", accent = false) },
            ) {
                Text(engine.label, style = MaterialTheme.typography.titleSmall)
                HintText(engine.detail)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EngineMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.engineMode == mode,
                            onClick = { vm.setEngineMode(mode) },
                            label = { Text(mode.label()) },
                        )
                    }
                }
                HintText(
                    "ONNX Runtime Android は依存に含めてあります。TtsEngine を実装したクラスを " +
                        "EngineProvider に接続すると、この画面の表示ごと本物に切り替わります。",
                )
            }
        }

        item {
            SectionCard(title = "モデルパック", subtitle = ModelPackDefaults.PACK_LABEL) {
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("配布元URL") },
                    placeholder = { Text("https://…/irodori-v5-pack.zip") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = shaDraft,
                    onValueChange = { shaDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("SHA-256（任意）") },
                    placeholder = { Text("ダウンロード後に検証します") },
                    singleLine = true,
                )

                PackStateView(pack)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val busy = pack is PackState.Downloading ||
                        pack is PackState.Verifying ||
                        pack is PackState.Extracting
                    if (busy) {
                        OutlinedButton(onClick = vm::cancelDownload, modifier = Modifier.weight(1f)) {
                            Text("キャンセル")
                        }
                    } else {
                        Button(
                            onClick = {
                                vm.setPackUrl(urlDraft)
                                vm.setPackSha256(shaDraft)
                                vm.downloadPack()
                            },
                            enabled = urlDraft.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) { Text(if (pack is PackState.Ready) "再ダウンロード" else "ダウンロード") }
                        OutlinedButton(onClick = vm::refreshPack) { Text("再確認") }
                    }
                }
                if (pack is PackState.Ready) {
                    OutlinedButton(onClick = vm::deletePack, modifier = Modifier.fillMaxWidth()) {
                        Text("パックを削除")
                    }
                }
                if (pack is PackState.Failed) {
                    TextButton(onClick = vm::dismissPackError) { Text("エラーを閉じる") }
                }
                HintText(
                    "パックはまだ公開されていません。README の変換手順（Kaggle / GitHub Actions）で作成し、" +
                        "zip のURLをここに貼ってください。",
                )
            }
        }

        item {
            SectionCard(
                title = "生成パラメータ（仮）",
                trailing = {
                    TextButton(onClick = vm::resetParameters) { Text("初期値") }
                },
            ) {
                ParamSlider(
                    title = "ステップ数",
                    valueText = "${settings.steps}",
                    value = settings.steps.toFloat(),
                    range = 4f..40f,
                    steps = 35,
                    onValueChange = { vm.setSteps(it.roundToInt()) },
                )
                ParamSlider(
                    title = "CFG: text",
                    valueText = "%.1f".format(settings.cfgText),
                    value = settings.cfgText,
                    range = 0f..8f,
                    steps = 15,
                    onValueChange = vm::setCfgText,
                )
                ParamSlider(
                    title = "CFG: voice",
                    valueText = "%.1f".format(settings.cfgVoice),
                    value = settings.cfgVoice,
                    range = 0f..8f,
                    steps = 15,
                    onValueChange = vm::setCfgVoice,
                )
                ParamSlider(
                    title = "CFG: style",
                    valueText = "%.1f".format(settings.cfgStyle),
                    value = settings.cfgStyle,
                    range = 0f..8f,
                    steps = 15,
                    onValueChange = vm::setCfgStyle,
                )
                ParamSlider(
                    title = "CFG: tag",
                    valueText = "%.1f".format(settings.cfgTag),
                    value = settings.cfgTag,
                    range = 0f..8f,
                    steps = 15,
                    onValueChange = vm::setCfgTag,
                )
                ParamSlider(
                    title = "長さ倍率（duration scale）",
                    valueText = "%.2f".format(settings.durationScale),
                    value = settings.durationScale,
                    range = 0.5f..2f,
                    steps = 29,
                    onValueChange = vm::setDurationScale,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("シードをランダムにする", style = MaterialTheme.typography.bodyMedium)
                        HintText("オフにすると同じシードで再現できます（実装時に有効化）")
                    }
                    Switch(
                        checked = settings.randomSeed,
                        onCheckedChange = vm::setRandomSeed,
                    )
                }
                if (!settings.randomSeed) {
                    OutlinedTextField(
                        value = seedDraft,
                        onValueChange = { input ->
                            val digits = input.filter { it.isDigit() }.take(10)
                            seedDraft = digits
                            vm.setSeed(digits.toIntOrNull() ?: 0)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("シード値") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
        }

        item {
            SectionCard(title = "このアプリについて") {
                Text("Irodori TTS for Android 0.1.0（UI骨格）", style = MaterialTheme.typography.bodyMedium)
                HintText("モデル: Aratako/Irodori-TTS-v5-Small（MIT）/ v5-Small-MF 対応予定")
                HintText("コーデック: Aratako/Semantic-DACVAE-Japanese-32dim（48 kHz, 25 fps latent）")
                HintText(
                    "このビルドの推論はスタブと端末TTSのみです。音声はIrodoriモデルで生成されません。",
                )
                HintText(
                    "声の複製は本人の同意がある音声のみに使用してください。生成音声を公開する場合は" +
                        "合成音声であることを明示してください。",
                )
            }
        }
    }
}

@Composable
private fun PackStateView(pack: PackState) {
    when (pack) {
        PackState.NotConfigured -> HintText("配布元URLが未設定です。")
        PackState.Idle -> HintText("未ダウンロードです。")
        is PackState.Downloading -> {
            LinearProgressIndicator(progress = { pack.progress }, modifier = Modifier.fillMaxWidth())
            Text(
                text = "${formatBytes(pack.downloaded)} / " +
                    (if (pack.total > 0) formatBytes(pack.total) else "不明") +
                    " ・ ${formatSpeed(pack.bytesPerSecond)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is PackState.Verifying -> {
            LinearProgressIndicator(progress = { pack.progress }, modifier = Modifier.fillMaxWidth())
            HintText("SHA-256 を検証しています…")
        }
        is PackState.Extracting -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            HintText("ZIPを展開しています…（${pack.entries} ファイル）")
        }
        is PackState.Ready -> {
            Text(
                text = "準備完了 ・ ${formatBytes(pack.sizeBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
            HintText(pack.root.absolutePath)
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
private fun ParamSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
        )
    }
}

private fun EngineMode.label(): String = when (this) {
    EngineMode.AUTO -> "自動"
    EngineMode.STUB -> "スタブ固定"
    EngineMode.SYSTEM -> "端末TTS固定"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824f)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576f)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024f)
    else -> "$bytes B"
}

private fun formatSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond <= 0L -> "—"
    bytesPerSecond >= 1_048_576L -> "%.1f MB/s".format(bytesPerSecond / 1_048_576f)
    else -> "%.0f KB/s".format(bytesPerSecond / 1_024f)
}
