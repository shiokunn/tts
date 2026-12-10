package dev.irodori.tts.ui.screens

import androidx.compose.foundation.layout.Arrangement
import dev.irodori.tts.ui.components.GlassChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.core.PackState
import dev.irodori.tts.engine.SpeechCppNative
import dev.irodori.tts.engine.EngineStatus
import dev.irodori.tts.BuildConfig
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.SectionTitle

/** Full-screen information pages opened from the generate screen's top-right icons. */
enum class InfoPage {
    ReleaseNotes,
    SupportedModels,
}

private data class ReleaseEntry(
    val version: String,
    val changes: List<String>,
)

/** Newest first. Kept in-app (no network) so it works fully offline. */
private val releaseEntries: List<ReleaseEntry> = listOf(
    ReleaseEntry(
        "v0.7.0",
        listOf(
            "設定画面をセクション式（アコーディオン）に再構成",
            "外観・推論エンジンをドロップダウンに変更",
            "生成パラメータに数値直接入力（Steps）を追加",
            "アプリ情報を独立画面に分離、モデルの削除時に確認を表示",
        ),
    ),
    ReleaseEntry(
        "v0.6.1",
        listOf(
            "対応モデル画面をモデルごとに整理（量子化はダウンロード時に選択）",
        ),
    ),
    ReleaseEntry(
        "v0.6.0",
        listOf(
            "対応モデル画面からモデルを直接ダウンロードできるように変更",
            "掲載モデルに Irodori-TTS MF v4.1 と Qwen3-TTS 0.6B を追加",
        ),
    ),
    ReleaseEntry(
        "v0.5.1",
        listOf(
            "リリース情報・設定画面の表記を調整",
        ),
    ),
    ReleaseEntry(
        "v0.5.0",
        listOf(
            "生成画面を刷新：上部のエンジンカードを廃止し、余白中心のレイアウトに変更",
            "右上アイコンから「リリース情報」と「対応モデル」画面を開けるように変更",
            "音声設定タブをセグメント表示にし、Liquid Glass の質感を微調整",
        ),
    ),
    ReleaseEntry(
        "v0.4.4",
        listOf(
            "タグカタログを上流の例に合わせて拡張（全25件）",
        ),
    ),
    ReleaseEntry(
        "v0.4.3",
        listOf(
            "音声生成が即座にクラッシュする問題を修正",
        ),
    ),
    ReleaseEntry(
        "v0.4.2",
        listOf(
            "画面下部タップで下タブを再表示する際の案内表示を削除",
        ),
    ),
    ReleaseEntry(
        "v0.4.1",
        listOf(
            "キャプションパネルの高さを最適化（無駄な余白を解消）",
            "画面下部をタップすると下タブを再表示できるように変更",
        ),
    ),
    ReleaseEntry(
        "v0.4.0",
        listOf(
            "バックグラウンド生成に対応（フォアグラウンドサービス・完了通知）",
        ),
    ),
    ReleaseEntry(
        "v0.3.2",
        listOf(
            "話し方・声質パネルの内容をスクロールなしで表示できるよう改善",
        ),
    ),
    ReleaseEntry(
        "v0.3.1",
        listOf(
            "モデル取得をダウンロードからファイルインポート方式に変更",
            "ボックスと内側余白の間隔を統一",
        ),
    ),
    ReleaseEntry(
        "v0.3.0",
        listOf(
            "speech.cpp CPUエンジンを搭載（Irodori-TTS v5 GGUF対応）",
            "設定画面からGGUFを取り込んで端末内で推論",
        ),
    ),
)

@Composable
fun ReleaseNotesScreen(onBack: () -> Unit) {
    InfoScaffold(title = "リリース情報", onBack = onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(releaseEntries, key = { it.version }) { entry ->
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = entry.version)
                    entry.changes.forEach { change ->
                        Text(
                            text = "・$change",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SupportedModelsScreen(
    onBack: () -> Unit,
    pack: PackState,
    onDownload: (ModelPackDefaults.DownloadableModel) -> Unit,
    onDelete: () -> Unit,
    onCancelDownload: () -> Unit,
) {
    val groups = remember { ModelPackDefaults.DOWNLOADABLE_MODELS.groupBy { it.family } }
    val busy = pack is PackState.Importing || pack is PackState.Downloading ||
        pack is PackState.Verifying || pack is PackState.Extracting
    InfoScaffold(title = "対応モデル", onBack = onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            groups.forEach { (family, models) ->
                item(key = "model-$family") {
                    ModelDownloadCard(
                        family = family,
                        models = models,
                        pack = pack,
                        busy = busy,
                        onDownload = onDownload,
                        onDelete = onDelete,
                        onCancelDownload = onCancelDownload,
                    )
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "モデル未取り込み時")
                    Text(
                        text = "端末TTS／スタブにフォールバックします（Irodoriモデルでの生成ではありません）。" +
                            "生成は設定 › 推論エンジンでも切り替えられます。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "出典: Irodori-TTS-v5-Small-GGUF / " +
                            "Irodori-TTS-v5-Small（MIT）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelDownloadCard(
    family: String,
    models: List<ModelPackDefaults.DownloadableModel>,
    pack: PackState,
    busy: Boolean,
    onDownload: (ModelPackDefaults.DownloadableModel) -> Unit,
    onDelete: () -> Unit,
    onCancelDownload: () -> Unit,
) {
    val installedFile = (pack as? PackState.Ready)?.modelFile?.name
    val installedHere = models.firstOrNull { it.fileName == installedFile }
    var selected by remember(family, installedFile) {
        mutableStateOf<ModelPackDefaults.DownloadableModel>(installedHere ?: models.first())
    }
    val downloading = pack as? PackState.Downloading

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle(title = family, subtitle = "GGUF")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            models.forEach { model ->
                GlassChip(
                    label = "${model.quantization} (${formatBytes(model.sizeBytes)})",
                    selected = model.fileName == selected.fileName,
                    onClick = { selected = model },
                )
            }
        }
        InfoRow(label = "サイズ", value = formatBytes(selected.sizeBytes))
        InfoRow(label = "対応エンジン", value = "speech.cpp（CPU）")
        InfoRow(label = "ライセンス", value = "MIT")
        if (selected.note.isNotEmpty()) {
            InfoRow(label = "特徴", value = selected.note)
        }
        when {
            installedHere != null && installedHere.fileName == selected.fileName -> Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "取り込み済み",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(label = "削除", onClick = onDelete)
            }
            downloading != null && downloading.fileName == selected.fileName -> {
                LinearProgressIndicator(
                    progress = { downloading.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${formatBytes(downloading.downloaded)} / " +
                        (if (downloading.total > 0) formatBytes(downloading.total) else "不明") +
                        " ・ ${formatSpeed(downloading.bytesPerSecond)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                GlassButton(
                    label = "キャンセル",
                    onClick = onCancelDownload,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> GlassButton(
                label = if (installedHere != null) "入れ替えダウンロード" else "ダウンロード",
                icon = Icons.Rounded.Download,
                accent = true,
                enabled = !busy,
                onClick = { onDownload(selected) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    pack: PackState,
    engine: EngineStatus,
) {
    val speechVersion = remember {
        runCatching { SpeechCppNative.nativeVersion() }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    InfoScaffold(title = "アプリについて", onBack = onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "バージョン")
                    InfoRow(label = "バージョン名", value = BuildConfig.VERSION_NAME)
                    InfoRow(label = "バージョンコード", value = BuildConfig.VERSION_CODE.toString())
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "モデル")
                    val ready = pack as? PackState.Ready
                    if (ready != null) {
                        InfoRow(label = "現在のモデル", value = ready.modelFile?.name ?: "—")
                        InfoRow(label = "サイズ", value = formatBytes(ready.sizeBytes))
                        InfoRow(label = "状態", value = "取り込み済み")
                    } else {
                        Text(
                            text = "モデルは取り込まれていません。設定 › モデル（GGUF）からインポートできます。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "エンジン")
                    InfoRow(label = "現在のエンジン", value = engine.label)
                    InfoRow(label = "speech.cpp", value = speechVersion ?: "—")
                    Text(
                        text = engine.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "コーデック")
                    Text(
                        text = "Semantic-DACVAE-Japanese-32dim（48 kHz）。対応モデルに内蔵されています。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "ライセンス・注意事項")
                    Text(
                        text = "ライセンス: MIT（アプリ本体 / 対応モデル）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "モデル未取り込み時は端末TTS／スタブにフォールバックします。" +
                            "speech.cpp のCPU推論は初回にモデル読み込みの時間がかかります。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "声の複製は本人の同意がある音声のみに使用してください。生成音声を公開する" +
                            "場合は合成音声であることを明示してください。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "戻る",
                onClick = onBack,
                size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private val ModelPackDefaults.DownloadableModel.quantization: String
    get() = fileName.removeSuffix(".gguf").substringAfterLast('-')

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
