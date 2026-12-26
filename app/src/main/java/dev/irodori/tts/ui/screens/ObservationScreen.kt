package dev.irodori.tts.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.core.AdvisoryVerdict
import dev.irodori.tts.core.ConfigPerformance
import dev.irodori.tts.core.ObservationAdvisory
import dev.irodori.tts.core.ObservationFormat
import dev.irodori.tts.core.ObservationKind
import dev.irodori.tts.core.ObservationResult
import dev.irodori.tts.core.ObservationSnapshot
import dev.irodori.tts.core.PerformanceObservation
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.SectionLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Phase 5 observation mode: view the separate versioned performance log, read the
 * evidence-based recommendation with sample counts, and delete history explicitly.
 * It never changes settings and never starts a measurement.
 */
@Composable
fun ObservationScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = remember(context) {
        (context.applicationContext as IrodoriApp).container
    }
    val recorder = container.observation
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<ObservationSnapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        loadError = null
        scope.launch {
            runCatching { recorder.snapshot() }
                .onSuccess {
                    snapshot = it
                    loading = false
                }
                .onFailure {
                    loadError = "性能履歴を読み込めませんでした"
                    loading = false
                }
        }
    }

    LaunchedEffect(Unit) { load() }
    BackHandler(onBack = onBack)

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
            Column(Modifier.weight(1f)) {
                Text(
                    text = "観察モード",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "性能履歴と構成の判定（設定は自動変更しません）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = "履歴を再読み込み",
                onClick = { if (!loading) load() },
                size = 44.dp,
            )
        }

        val current = snapshot
        val observations = current?.observations.orEmpty()
        val advisory = current?.advisory
        val counts = observations.groupingBy { it.result }.eachCount()

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("判定")
                    if (loading && current == null) {
                        Text(
                            text = "読み込み中…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (loadError != null) {
                        Text(
                            text = loadError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (advisory != null) {
                        AdvisoryCard(advisory)
                    }
                    Text(
                        text = "推奨は候補の表示のみです。生成構成や設定を自動で変更することはありません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("比較条件と保存方針")
                    Text(
                        text = "・速度判定には、同一端末・モデル・入力条件の詳細ベンチマーク（本番と同じ4スレッド、warm、外れ値除外後に有効5件以上）だけを使用します。\n" +
                            "・固定17字を1回だけの簡易計測、cold計測、自動スレッド、通常生成、キャンセル・エラー・フォールバックは速度判定に使いません。\n" +
                            "・測定不足の場合は「判断不能」と表示します。\n" +
                            "・観察モードは追加のバックグラウンド計測を行いません。測定はベンチマーク画面から明示的に実行したときだけです。\n" +
                            "・本文・キャプション・参照音声・ファイル名/パス・端末固有IDは保存しません。\n" +
                            "・保存先は独立したバージョン付きファイルで、既存の設定・履歴形式は変更しません。上限は最大 " +
                            "${ObservationFormat.DEFAULT_MAX_RECORDS} 件 / ${ObservationFormat.DEFAULT_MAX_BYTES / 1024} KiB（古い順に削除）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("性能履歴", modifier = Modifier.weight(1f))
                        GlassPill(text = "${observations.size} 件")
                    }
                    Text(
                        text = outcomeCountsText(counts),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "成功・キャンセル・異常終了（前回プロセスの中断）・エラー・フォールバックを区別して保存しています。RUNNING のまま残った記録は次回起動時に異常終了として扱います。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GlassButton(
                            label = "削除",
                            icon = Icons.Rounded.Delete,
                            enabled = observations.isNotEmpty() && !loading,
                            onClick = { confirmClear = true },
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            label = "再読み込み",
                            icon = Icons.Rounded.Refresh,
                            enabled = !loading,
                            onClick = { load() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (observations.isNotEmpty()) {
                val recent = observations.sortedByDescending { it.recordedAtMs }
                items(recent, key = { it.id }) { observation ->
                    ObservationHistoryRow(observation)
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("性能履歴を削除") },
            text = { Text("保存済みの観察モード性能履歴をすべて削除します。設定・生成履歴・音声ファイルは削除しません。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        loading = true
                        scope.launch {
                            runCatching { recorder.clear() }
                            runCatching { recorder.snapshot() }
                                .onSuccess {
                                    snapshot = it
                                    loadError = null
                                }
                                .onFailure { loadError = "性能履歴を削除した後の読み込みに失敗しました" }
                            loading = false
                        }
                    },
                ) { Text("削除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("キャンセル") }
            },
        )
    }
}

@Composable
private fun AdvisoryCard(advisory: ObservationAdvisory) {
    val color = when (advisory.verdict) {
        AdvisoryVerdict.CANDIDATE -> MaterialTheme.colorScheme.primary
        AdvisoryVerdict.KEEP_CURRENT -> MaterialTheme.colorScheme.tertiary
        AdvisoryVerdict.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = advisory.headline,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
    Text(
        text = advisory.reason,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    advisory.scopeDescription?.let { scope ->
        Text(
            text = "比較対象: $scope",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    advisory.baseline?.let { baseline ->
        Text(
            text = "基準構成:",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        PerformanceStatsLine(baseline)
    }
    advisory.candidate?.let { candidate ->
        Text(
            text = "比較候補:",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp),
        )
        PerformanceStatsLine(candidate)
    }
    if (advisory.totalRecords > 0) {
        Text(
            text = "履歴 ${advisory.totalRecords} 件 / 判定に使える構成 ${advisory.eligibleConfigCount} 件 / 有効サンプル ${advisory.eligibleSampleCount} 件",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun PerformanceStatsLine(stats: ConfigPerformance) {
    val median = stats.medianMs?.let { String.format(Locale.US, "%.0fms", it) } ?: "—"
    val iqr = stats.iqrMs?.let { String.format(Locale.US, "%.0fms", it) } ?: "—"
    val failure = stats.failureRate?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "—"
    Text(
        text = "${stats.label}\n" +
            "有効 n=${stats.validCount}（元 ${stats.successCount}・外れ値 ${stats.outlierCount}） / 中央値 $median / IQR $iqr / 失敗率 $failure",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun ObservationHistoryRow(observation: PerformanceObservation) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = observationTime(observation.recordedAtMs),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            GlassPill(
                text = resultLabel(observation.result),
                accent = observation.result == ObservationResult.SUCCESS,
            )
        }
        Text(
            text = "${kindLabel(observation.kind)} / ${workloadLabel(observation.workload)} / ${observation.threads}スレッド",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 4.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${observation.engineId} / ${observation.engineVariant} / ${observation.codecVariant}" +
                (if (observation.codecUpQ8) " + UP_Q8" else "") +
                " / Steps ${if (observation.params.steps == 0) "自動" else observation.params.steps}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val metrics = buildList {
            observation.elapsedMs?.let { add("合計 ${it}ms") }
            observation.audioMs?.let { add("音声 ${it}ms") }
            observation.rtf?.let { add("RTF ${String.format(Locale.US, "%.2f", it)}") }
            observation.cpuCores?.let { add("コア相当 ${String.format(Locale.US, "%.1f", it)}") }
            observation.errorCategory?.let { add("区分 $it") }
        }.joinToString(" / ")
        if (metrics.isNotBlank()) {
            Text(
                text = metrics,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

private fun outcomeCountsText(counts: Map<ObservationResult, Int>): String =
    "成功 ${counts[ObservationResult.SUCCESS] ?: 0}・キャンセル ${counts[ObservationResult.CANCELLED] ?: 0}・" +
        "異常終了 ${counts[ObservationResult.ABNORMAL] ?: 0}・エラー ${counts[ObservationResult.ERROR] ?: 0}・" +
        "フォールバック ${counts[ObservationResult.FALLBACK] ?: 0}・実行中 ${counts[ObservationResult.RUNNING] ?: 0}"

private fun resultLabel(result: ObservationResult): String = when (result) {
    ObservationResult.RUNNING -> "実行中"
    ObservationResult.SUCCESS -> "成功"
    ObservationResult.CANCELLED -> "キャンセル"
    ObservationResult.ERROR -> "エラー"
    ObservationResult.FALLBACK -> "フォールバック"
    ObservationResult.ABNORMAL -> "異常終了"
}

private fun kindLabel(kind: ObservationKind): String = when (kind) {
    ObservationKind.GENERATION -> "音声生成"
    ObservationKind.BENCHMARK_RUN -> "計測実行"
    ObservationKind.BENCHMARK_COLD -> "計測 cold"
    ObservationKind.BENCHMARK_WARM -> "計測 warm"
}

private fun workloadLabel(workload: String): String = when (workload) {
    ObservationFormat.WORKLOAD_SPEECH_17 -> "固定17字"
    ObservationFormat.WORKLOAD_SPEECH_53 -> "固定53字"
    ObservationFormat.WORKLOAD_GENERATION -> "通常生成"
    else -> workload
}

private fun observationTime(ms: Long): String =
    SimpleDateFormat("MM/dd HH:mm:ss", Locale.JAPAN).format(Date(ms))
