package dev.irodori.tts.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalContext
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
import java.io.File
import dev.irodori.tts.engine.SpeechCppNative
import dev.irodori.tts.engine.EngineStatus
import dev.irodori.tts.BuildConfig
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
        "v1.2.0",
        listOf(
            "文章入力 → タグ編集 → 音声生成設定の3ステップ画面に刷新",
            "タグ編集で左右分割・長押しドラッグ配置・スコープ範囲選択・Undo/Redoに対応",
            "生成構成（エンジン/Codec）の変更シートと詳細設定の折りたたみを追加（高速化バリアントは未対応のため無効表示）",
            "アプリについて画面から個人データを含まない診断ログをTXT出力できるようにしました",
        ),
    ),
    ReleaseEntry(
        "v1.1.1",
        listOf(
            "モデルカードの使用中表示を修正",
        ),
    ),
    ReleaseEntry(
        "v1.1.0",
        listOf(
            "インストール済みモデルを保持しながら切り替えられるようにしました",
        ),
    ),
    ReleaseEntry(
        "v1.0.4",
        listOf(
            "計測デバッグ画面を追加（内部用）",
        ),
    ),
    ReleaseEntry(
        "v1.0.3",
        listOf(
            "高性能SoC向け最適化ビルド（Performance）を追加",
        ),
    ),
    ReleaseEntry(
        "v1.0.2",
        listOf(
            "テーマから文章を作る機能を追加（端末内LLM）",
            "長い文章を自動で分割して生成できるようになりました",
        ),
    ),
    ReleaseEntry(
        "v1.0.1",
        listOf(
            "テーマから文章を作る画面を追加（UIのみ）",
        ),
    ),
    ReleaseEntry(
        "v1.0.0",
        listOf(
            "初回正式リリース",
            "端末内音声合成（Irodori-TTS / Qwen3-TTS / ZONOS3-Mini）",
        ),
    ),
    ReleaseEntry(
        "v0.8.7",
        listOf(
            "キーボード表示中は生成バーを非表示に変更",
        ),
    ),
    ReleaseEntry(
        "v0.8.6",
        listOf(
            "キーボード表示中にタグを押しやすく改善",
        ),
    ),
    ReleaseEntry(
        "v0.8.5",
        listOf(
            "文章の改行とタップ領域を調整",
        ),
    ),
    ReleaseEntry(
        "v0.8.4",
        listOf(
            "生成バーは常に下部に固定表示",
        ),
    ),
    ReleaseEntry(
        "v0.8.3",
        listOf(
            "文字入力時の下部バーの動きを滑らかに改善",
        ),
    ),
    ReleaseEntry(
        "v0.8.2",
        listOf(
            "対応モデル画面の不要な説明を削除",
        ),
    ),
    ReleaseEntry(
        "v0.8.1",
        listOf(
            "対応モデルは特徴のみ表示に変更",
            "表記を整理（用語の統一）",
        ),
    ),
    ReleaseEntry(
        "v0.8.0",
        listOf(
            "ZONOS3-Mini（CrispASR）に対応モデルとして追加",
        ),
    ),
    ReleaseEntry(
        "v0.7.2",
        listOf(
            "対応モデルを Irodori v5 / Qwen3-TTS に整理（量子化は固定）",
            "エンジン選択肢を整理",
        ),
    ),
    ReleaseEntry(
        "v0.7.1",
        listOf(
            "戻るボタンで前の画面へ戻るよう改善",
            "アプリ情報表示中は下部バーを非表示に変更",
        ),
    ),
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
    onDelete: (ModelPackDefaults.DownloadableModel) -> Unit,
    onActivate: (ModelPackDefaults.DownloadableModel) -> Unit,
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
                val model = models.first()
                item(key = "model-$family") {
                    ModelDownloadCard(
                        family = family,
                        model = model,
                        pack = pack,
                        busy = busy,
                        onDownload = onDownload,
                        onDelete = onDelete,
                        onActivate = onActivate,
                        onCancelDownload = onCancelDownload,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelDownloadCard(
    family: String,
    model: ModelPackDefaults.DownloadableModel,
    pack: PackState,
    busy: Boolean,
    onDownload: (ModelPackDefaults.DownloadableModel) -> Unit,
    onDelete: (ModelPackDefaults.DownloadableModel) -> Unit,
    onActivate: (ModelPackDefaults.DownloadableModel) -> Unit,
    onCancelDownload: () -> Unit,
) {
    val ready = pack as? PackState.Ready
    val root = ready?.root
    val installed = root != null && File(root, model.fileName).isFile &&
        (model.companion == null || File(root, model.companion.fileName).isFile)
    val downloading = pack as? PackState.Downloading

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle(
            title = family,
            subtitle = "GGUF ・ ${formatBytes(model.sizeBytes + (model.companion?.sizeBytes ?: 0L))}",
        )
        if (model.specialty.isNotEmpty()) {
            Text(
                text = model.specialty,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            installed -> Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isActive = if (model.companion != null) {
                    ready?.activeIsZonos == true
                } else {
                    ready?.activeIsZonos != true && ready?.modelFile?.name == model.fileName
                }
                Text(
                    text = if (isActive) "使用中" else "取り込み済み",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f),
                )
                if (!isActive) {
                    GlassButton(label = "入れ替え", onClick = { onActivate(model) })
                    Spacer(Modifier.width(8.dp))
                }
                GlassButton(label = "削除", onClick = { onDelete(model) })
            }
            downloading != null &&
                (downloading.fileName == model.fileName ||
                    downloading.fileName == model.companion?.fileName) -> {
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
                label = if ((pack as? PackState.Ready)?.modelFile != null) "入れ替え" else "ダウンロード",
                icon = Icons.Rounded.Download,
                accent = true,
                enabled = !busy,
                onClick = { onDownload(model) },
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
    // DEBUG-ONLY entry point; remove together with BenchmarkScreen.
    onOpenBenchmark: () -> Unit = {},
    onOpenObservation: () -> Unit = {},
    diagnosticsLogText: () -> String = { "" },
) {
    val context = LocalContext.current
    var exportMessage by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(diagnosticsLogText().toByteArray(Charsets.UTF_8))
                } ?: error("no output stream")
            }.isSuccess
            exportMessage = if (ok) "ログを書き出しました" else "ログの書き出しに失敗しました"
        }
    }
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
                        InfoRow(label = "現在のモデル", value = ready.displayName)
                        InfoRow(label = "サイズ", value = formatBytes(ready.sizeBytes))
                        InfoRow(label = "状態", value = "取り込み済み")
                    } else {
                        Text(
                            text = "モデルは取り込まれていません。\n設定 › モデル（GGUF）からインポートできます。",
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
                        text = "Semantic-DACVAE-Japanese-32dim（48 kHz）。\n対応モデルに内蔵されています。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "診断ログ")
                    Text(
                        text = "生成時の選択/実行エンジン・Codec・モデル情報・推論設定・各段階の時間・RTF・メモリ・フォールバック理由・エラーと、再生の状態遷移・音声フォーカス・準備/開始/シーク時間をTXTで書き出せます。本文・キャプション・参照音声・ファイルパスなどの個人的なデータは含みません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GlassButton(
                        label = "ログをTXTで書き出す",
                        onClick = {
                            exportLauncher.launch(
                                "irodori-diagnostics-${System.currentTimeMillis()}.txt",
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                    exportMessage?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            item {
                // Phase 5 observation mode: separate versioned log; no automatic setting changes.
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionTitle(title = "観察モード")
                    Text(
                        text = "性能履歴の確認・削除と、比較可能な計測だけを使った構成判定を表示します。設定の自動変更やバックグラウンド計測は行いません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GlassButton(
                        label = "性能履歴と判定を見る",
                        onClick = onOpenObservation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
            }
            item {
                // DEBUG-ONLY: benchmark entry (remove with BenchmarkScreen.kt).
                GlassCard(Modifier.fillMaxWidth()) {
                    TextButton(onClick = onOpenBenchmark) {
                        Text("計測（デバッグ）")
                    }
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
                        text = "声の複製は同意のある音声のみに使用してください。",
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
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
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
