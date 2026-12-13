package dev.irodori.tts.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import dev.irodori.tts.BuildConfig
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.engine.BenchmarkRunner
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.SectionLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * DEBUG-ONLY benchmark screen (delete this file and its About entry to remove).
 * Runs fixed workloads through the real engines and reports in-process timings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BenchmarkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = remember(context) {
        (context.applicationContext as IrodoriApp).container
    }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var threadSel by remember { mutableStateOf<String?>(null) }
    val threads: Int? = when (threadSel) {
        "4" -> 4
        "6" -> 6
        "8" -> 8
        else -> null
    }
    val scope = rememberCoroutineScope()

    fun batteryTempC(): String {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return "?"
        val t = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (t == Int.MIN_VALUE) "?" else "%.1f".format(t / 10.0)
    }

    fun run(label: String, block: suspend () -> List<String>) {
        if (running) return
        running = true
        val tempBefore = batteryTempC()
        job = scope.launch {
            try {
                val lines = block()
                results = results + lines + "battery: ${tempBefore}°C -> ${batteryTempC()}°C ($label)"
            } catch (cancelled: CancellationException) {
                results = results + "$label: キャンセル"
            } catch (failure: Exception) {
                results = results + "$label: 失敗 ${failure.message ?: failure.javaClass.simpleName}"
            } finally {
                running = false
            }
        }
    }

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
                text = "計測（デバッグ）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("対象")
                    Text(
                        text = "${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR}/${BuildConfig.BUILD_TYPE})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    SectionLabel("スレッド数")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (opt in listOf(null, "4", "6", "8")) {
                            GlassChip(
                                label = opt ?: "自動",
                                selected = threadSel == opt,
                                onClick = { threadSel = opt },
                            )
                        }
                    }
                    if (running) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("LLM下書き")
                    GlassButton(
                        label = "LLM KV比較（正当性）",
                        onClick = {
                            run("llmKv") {
                                BenchmarkRunner.measureLlmKvCompare(
                                    container.llmModels,
                                    container.themeText,
                                    threads = threads ?: 0,
                                )
                            }
                        },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GlassButton(
                        label = "LLMを計測",
                        onClick = {
                            run("LLM") {
                                BenchmarkRunner.measureLlm(
                                    container.llmModels,
                                    container.themeText,
                                    threads = threads ?: 0,
                                )
                            }
                        },
                        enabled = !running,
                        accent = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("音声合成（現在のエンジン）")
                    GlassButton(
                        label = "17字を計測（cold+warm×3）",
                        onClick = {
                            run("speech17") {
                                BenchmarkRunner.measureSpeech(
                                    engine = container.engines.resolveNow(),
                                    params = container.settings.state.value.toGenerationParams().copy(seed = 1),
                                    use53 = false,
                                    threads = threads,
                                    warmRepeats = 3,
                                    batteryTempProvider = { batteryTempC() },
                                )
                            }
                        },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GlassButton(
                        label = "stepsスイープ（0/4/8/12/18・17字）",
                        onClick = {
                            run("stepsSweep") {
                                BenchmarkRunner.measureStepsSweep(
                                    engine = container.engines.resolveNow(),
                                    baseParams = container.settings.state.value.toGenerationParams(),
                                    use53 = false,
                                    threads = threads,
                                    batteryTempProvider = { batteryTempC() },
                                )
                            }
                        },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GlassButton(
                        label = "17字を計測（ggmlプロファイル）",
                        onClick = {
                            run("ggmlProfile") {
                                BenchmarkRunner.measureSpeech(
                                    engine = container.engines.resolveNow(),
                                    params = container.settings.state.value.toGenerationParams().copy(seed = 1),
                                    use53 = false,
                                    threads = threads,
                                    warmRepeats = 1,
                                    batteryTempProvider = { batteryTempC() },
                                    ggmlProfile = true,
                                )
                            }
                        },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GlassButton(
                        label = "53字を計測（cold+warm）",
                        onClick = {
                            run("speech53") {
                                BenchmarkRunner.measureSpeech(
                                    engine = container.engines.resolveNow(),
                                    params = container.settings.state.value.toGenerationParams().copy(seed = 1),
                                    use53 = true,
                                    threads = threads,
                                    warmRepeats = 1,
                                    batteryTempProvider = { batteryTempC() },
                                )
                            }
                        },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (results.isNotEmpty()) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        SectionLabel("結果")
                        results.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        GlassButton(
                            label = "結果をコピー",
                            onClick = {
                                val clipboard =
                                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("benchmark", results.joinToString("\n")),
                                )
                            },
                            enabled = !running,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (running) {
                            GlassButton(
                                label = "キャンセル",
                                onClick = { job?.cancel() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
