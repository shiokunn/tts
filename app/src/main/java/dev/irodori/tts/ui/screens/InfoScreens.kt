package dev.irodori.tts.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.core.PackState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(
                        title = "speech.cpp（CPU）",
                        subtitle = "Android ARM64 のCPUで推論します（GPUは使いません）",
                    )
                    Text(
                        text = "speech.cpp が対応し、スマートフォンで動かせるモデルだけを掲載しています。" +
                            "気に入ったモデルはここから直接ダウンロードして取り込めます。" +
                            "ダウンロードせず手元のファイルから選ぶ場合は、設定 › モデル（GGUF）をご利用ください。" +
                            "公開されているファイルはサイズとSHA-256で検証されます。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            groups.forEach { (family, models) ->
                item(key = "family-$family") {
                    SectionLabel(family)
                }
                items(models, key = { it.fileName }) { model ->
                    val installed = (pack as? PackState.Ready)?.modelFile?.name == model.fileName
                    val downloading = pack as? PackState.Downloading

                    GlassCard(Modifier.fillMaxWidth()) {
                        SectionTitle(
                            title = model.fileName,
                            subtitle = "GGUF (${model.quantization})",
                        )
                        InfoRow(label = "サイズ", value = formatBytes(model.sizeBytes))
                        InfoRow(label = "対応エンジン", value = "speech.cpp（CPU）")
                        InfoRow(label = "ライセンス", value = "MIT")
                        if (model.note.isNotEmpty()) {
                            InfoRow(label = "特徴", value = model.note)
                        }
                        when {
                            installed -> Row(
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
                            downloading != null && downloading.fileName == model.fileName -> {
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
                                label = "ダウンロード",
                                icon = Icons.Rounded.Download,
                                accent = true,
                                enabled = !busy,
                                onClick = { onDownload(model) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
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
