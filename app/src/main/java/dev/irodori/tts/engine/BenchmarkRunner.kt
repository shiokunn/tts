package dev.irodori.tts.engine

import android.os.Process
import android.os.SystemClock
import dev.irodori.tts.core.LlmModelManager
import dev.irodori.tts.core.ObservationKind
import dev.irodori.tts.core.ObservationParams
import dev.irodori.tts.core.ObservationRecorder
import dev.irodori.tts.core.ObservationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * DEBUG-ONLY measurement helpers for on-device performance comparison
 * (Standard vs Performance flavors, thread counts). Delete this file together
 * with ui/screens/BenchmarkScreen.kt to remove the feature entirely.
 *
 * Intervals (all wall-clock, in-process; no UI polling):
 * - LLM load: direct nativeLoad call (model + context + template init).
 * - LLM draft: themeText.generate() start -> first/last token callbacks.
 *   The tag-choice stage runs after the last draft token, so
 *   draftRate uses (lastToken-firstToken) and excludes it.
 * - Speech cold: synthesize() entry -> first progress >= 0.07 (load done,
 *   emitted by the engine after native load) approximates load time;
 *   synth start is the first progress >= 0.12. Warm runs repeat the same
 *   synthesis and report median/min/max.
 * CPU time is process CPU time (Process.getElapsedCpuTime) over the interval;
 * cpuCores = cpuDelta / wallDelta estimates average core utilization.
 */
object BenchmarkRunner {

    private const val GREETING = "こんにちは。今日はいい天気ですね。"
    private const val TEXT_53 =
        "しとしとと雨が降り続く午後でした。小さな少女は急いでいたので、傘を忘れてしまったことに気づきませんでした。"

    private fun cpuMs(): Long = runCatching { Process.getElapsedCpuTime() }.getOrDefault(0L)

    /** Process RSS in KiB from /proc/self/status (-1 when unavailable). */
    private fun rssKiB(field: String = "VmRSS"): Long = runCatching {
        java.io.File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("$field:") }
                ?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull() ?: -1L
        }
    }.getOrDefault(-1L)

    private fun cores(cpuDeltaMs: Long, wallMs: Long): String =
        "%.1f".format(cpuDeltaMs.toDouble() / wallMs.coerceAtLeast(1))

    /** Cold load + short draft generation through the theme-writing engine. */
    suspend fun measureLlm(
        models: LlmModelManager,
        themeText: ThemeTextEngine,
        threads: Int = 0,
    ): List<String> = withContext(Dispatchers.Default) {
        val file = models.readyFile()
            ?: return@withContext listOf("LLM: モデルがありません")
        if (!LlmNative.available) return@withContext listOf("LLM: ネイティブ未読込")
        val tag = if (threads > 0) "t=$threads" else "t=auto"
        themeText.unload()
        val t0 = System.currentTimeMillis()
        val c0 = cpuMs()
        val loadError = LlmNative.nativeLoad(file.absolutePath, threads)
        val loadMs = System.currentTimeMillis() - t0
        val loadCpu = cpuMs() - c0
        if (loadError.isNotEmpty()) return@withContext listOf("LLM load失敗: $loadError")

        try {
            var tokens = 0L
            var firstTokenAt = 0L
            var lastTokenAt = 0L
            val genStart = System.currentTimeMillis()
            val genCpu0 = cpuMs()
            val result = themeText.generate(
                ThemeTextEngine.Request(
                    theme = "雨の日に傘を忘れた少女と、駅前で相合い傘をする人との出会い",
                    tone = "ナレーション",
                    lengthLabel = "短文（約200字）",
                    keywords = "",
                    extra = "",
                    autoTagGlobal = true,
                    autoTagInline = false,
                ),
            ) {
                val now = System.currentTimeMillis()
                if (tokens == 0L) firstTokenAt = now
                lastTokenAt = now
                tokens++
            }
            val totalMs = System.currentTimeMillis() - genStart
            val genCpu = cpuMs() - genCpu0
            val firstMs = if (firstTokenAt > 0) firstTokenAt - genStart else -1
            val draftMs = if (lastTokenAt > 0) lastTokenAt - genStart else totalMs
            val tokenSpanMs = (lastTokenAt - firstTokenAt).coerceAtLeast(1)
            val draftRate = tokens * 1000.0 / tokenSpanMs
            val tagStageMs = (totalMs - draftMs).coerceAtLeast(0)
            listOf(
                "LLM $tag load: ${loadMs}ms cpuCores=${cores(loadCpu, loadMs)}",
                "LLM $tag draft(短文): total=${totalMs}ms firstToken=${firstMs}ms " +
                    "draft=${draftMs}ms tagStage=${tagStageMs}ms tokens=$tokens " +
                    "draftRate=${"%.1f".format(draftRate)}tok/s cpuCores=${cores(genCpu, totalMs)}",
                "LLM $tag tag: ${result.globalTagLabel ?: "なし"} / chars=${result.text.length}",
            )
        } finally {
            // Restore auto-thread behavior for normal product use.
            themeText.unload()
        }
    }

    /**
     * KV-reuse equivalence check (correctness, not speed): runs the same
     * greedy chat with reuse OFF, then ON twice (prime + identical-prompt
     * reuse). Compares generated text and last-prompt-token logits
     * (argmax + sum of squares) between OFF and the reused run. Equality is
     * the acceptance criterion for enabling reusePrefix anywhere.
     */
    suspend fun measureLlmKvCompare(
        models: LlmModelManager,
        themeText: ThemeTextEngine,
        threads: Int = 0,
    ): List<String> = withContext(Dispatchers.Default) {
        val file = models.readyFile()
            ?: return@withContext listOf("LLM KV比較: モデルがありません")
        if (!LlmNative.available) return@withContext listOf("LLM KV比較: ネイティブ未読込")
        themeText.unload()
        val loadError = LlmNative.nativeLoad(file.absolutePath, threads)
        if (loadError.isNotEmpty()) return@withContext listOf("LLM KV比較 load失敗: $loadError")
        fun checksum(logits: FloatArray): String {
            if (logits.isEmpty()) return "empty"
            var bestIdx = 0
            var best = logits[0]
            var sumsq = 0.0
            for (i in logits.indices) {
                val v = logits[i].toDouble()
                sumsq += v * v
                if (logits[i] > best) {
                    best = logits[i]
                    bestIdx = i
                }
            }
            return "argmax=$bestIdx sumsq=%.4f n=%d".format(sumsq, logits.size)
        }
        val system = "あなたは日本語の文章作成アシスタントです。"
        val user = "雨の日に傘を忘れた少女について、短い一文を書いてください。"
        fun run(reuse: Boolean): Pair<String, String> {
            val text = LlmNative.nativeGenerate(system, user, 32, 0f, null, reuse)
            val status = LlmNative.nativeLastStatus()
            require(status == 0) { "nativeGenerate status=$status ${LlmNative.nativeLastError()}" }
            return text.trim() to checksum(LlmNative.nativeLastPromptLogits())
        }
        try {
            val (offText, offLogits) = run(false)
            run(true) // prime the cached prompt
            val t0 = System.currentTimeMillis()
            val (onText, onLogits) = run(true) // identical prompt: suffix = last token only
            val reuseMs = System.currentTimeMillis() - t0
            listOf(
                "LLM KV比較 reuse=OFF: logits $offLogits text=「$offText」",
                "LLM KV比較 reuse=ON(同一prompt): logits $onLogits text=「$onText」 (${reuseMs}ms)",
                "LLM KV比較 一致判定: logits=${offLogits == onLogits} text=${offText == onText}",
            )
        } finally {
            themeText.unload()
        }
    }

    /**
     * Cold + warm synthesis through a TTS engine with fixed seed.
     * [threads] null = native auto (availableProcessors, cap 8), deliberately
     * NOT the production default: the performance flavor defaults production
     * loads to 4 threads ([engineLoadThreads]) while this chip must keep
     * measuring native auto for comparability with earlier campaigns.
     * [warmRepeats] additional warm runs; a median summary line is emitted
     * when more than one warm run completes.
     */
    suspend fun measureSpeech(
        engine: TtsEngine,
        params: GenerationParams,
        use53: Boolean,
        threads: Int? = null,
        warmRepeats: Int = 1,
        batteryTempProvider: () -> String = { "?" },
        ggmlProfile: Boolean = false,
        chainLongText: Boolean = false,
        /** Experiments patch env controls (default off; restored after the run). */
        mfFrontLoaded: Boolean = false,
        codecCeiling: Int = 0,
        /** Phase 5 observation recorder; disabled for profiled/experimental runs. */
        observation: ObservationRecorder? = null,
    ): List<String> = withContext(Dispatchers.Default) {
        val text = if (use53) TEXT_53 else GREETING
        val tag = if (use53) "53字" else "17字"
        val resolvedThreads = threads?.coerceIn(1, 16)
            ?: Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        val threadTag = if (threads == null) "t=auto($resolvedThreads) " else "t=$resolvedThreads "
        val lines = mutableListOf<String>()
        // A four-core device's auto run is not a controlled production-thread trial.
        val observationThreads = if (threads == null) "auto" else resolvedThreads.toString()
        val workload = if (use53) "speech53" else "speech17"
        val observationParams = ObservationParams.from(params)
        val recorder = observation?.takeIf {
            !ggmlProfile && !chainLongText && !mfFrontLoaded && codecCeiling == 0 &&
                (engine as? ZonosEngine)?.experimentalSplitDecode != true
        }
        val observationId = recorder?.let { activeRecorder ->
            runCatching {
                activeRecorder.beginBenchmarkRun(
                    workload = workload,
                    params = observationParams,
                    engineId = engine.id,
                    threads = observationThreads,
                )
            }.getOrNull()
        }
        val observationStartedAt = SystemClock.elapsedRealtime()
        var observationFinished = false
        setBenchThreads(engine, resolvedThreads)
        val speechEngine = engine as? SpeechCppIrodoriEngine
        if (chainLongText && speechEngine != null) {
            speechEngine.chainLongTextInOneRequest = true
        }
        if (speechEngine != null && SpeechCppNative.available) {
            runCatching {
                SpeechCppNative.nativeSetEnv(
                    "IRODORI_MF_SCHEDULE",
                    if (mfFrontLoaded) "frontloaded" else null,
                )
                SpeechCppNative.nativeSetEnv(
                    "IRODORI_CODEC_CEILING",
                    if (codecCeiling > 0) codecCeiling.toString() else null,
                )
            }
        }
        val profileOn = ggmlProfile && speechEngine != null && SpeechCppNative.available
        if (profileOn) {
            runCatching {
                SpeechCppNative.nativeGgmlProfileSetEnabled(true)
                SpeechCppNative.nativeGgmlProfileReset()
                SpeechCppNative.nativeGgmlProfileSnapshot() // baseline (discarded)
            }
        }
        try {
            try {
                val warmTotals = mutableListOf<Long>()
                val runs = warmRepeats + 1
                for (i in 0 until runs) {
                    val cold = i == 0
                    if (cold) engine.close()
                    var loadAt = 0L
                    var synthStartAt = 0L
                    val t0 = SystemClock.elapsedRealtime()
                    val c0 = cpuMs()
                    val result = engine.synthesize(
                        SynthesisRequest(
                            text = text,
                            voiceCaption = "",
                            styleCaption = "",
                            referenceAudio = null,
                            params = params,
                        ),
                    ) { progress, _ ->
                        val now = SystemClock.elapsedRealtime()
                        if (loadAt == 0L && progress >= 0.07f) loadAt = now
                        if (synthStartAt == 0L && progress >= 0.12f) synthStartAt = now
                    }
                    val totalMs = SystemClock.elapsedRealtime() - t0
                    val cpuDelta = cpuMs() - c0
                    val rssAfter = rssKiB()
                    val battAfter = batteryTempProvider()
                    val loadMs = if (loadAt > 0) loadAt - t0 else -1
                    val synthStartMs = if (synthStartAt > 0) synthStartAt - t0 else -1
                    val synthMs = if (loadMs >= 0) (totalMs - loadMs).coerceAtLeast(0) else totalMs
                    val rtf = synthMs.toDouble() / result.durationMs.coerceAtLeast(1)
                    val cpuCores = cpuDelta.toDouble() / totalMs.coerceAtLeast(1)
                    val label = if (cold) "cold" else "warm$i"
                    lines += "${engine.id} $threadTag$tag $label: total=${totalMs}ms " +
                        "load≈${loadMs}ms synthStart≈${synthStartMs}ms synth≈${synthMs}ms " +
                        "audio=${result.durationMs}ms rtf≈${"%.2f".format(rtf)} " +
                        "cpuCores=${"%.1f".format(cpuCores)} steps=${params.steps} " +
                        "rss=${rssAfter}KiB processPeak=${rssKiB("VmHWM")}KiB batt=${battAfter}C " +
                        "edition=${dev.irodori.tts.BuildConfig.FLAVOR}"
                    if (recorder != null && observationId != null) {
                        runCatching {
                            recorder.recordBenchmarkSample(
                                kind = if (cold) {
                                    ObservationKind.BENCHMARK_COLD
                                } else {
                                    ObservationKind.BENCHMARK_WARM
                                },
                                workload = workload,
                                params = observationParams,
                                engineId = engine.id,
                                threads = observationThreads,
                                elapsedMs = totalMs,
                                audioMs = result.durationMs,
                                rtf = rtf,
                                cpuCores = cpuCores,
                            )
                        }
                    }
                    if (engine is SpeechCppIrodoriEngine) {
                        lines += "  stages: ${engine.lastTimings.summary(result.durationMs)}"
                        if (engine.modelInfo.isNotBlank()) {
                            lines += "  model: ${engine.modelInfo}"
                        }
                    }
                    if (profileOn) {
                        runCatching { SpeechCppNative.nativeGgmlProfileSnapshot() }
                            .getOrDefault("")
                            .lineSequence()
                            .forEach { lines += "  ggml[$label]: $it" }
                    }
                    if (!cold) warmTotals += totalMs
                }
                if (warmTotals.size > 1) {
                    lines += "${engine.id} $threadTag$tag warmStats: " +
                        "median=${medianMs(warmTotals)}ms min=${warmTotals.min()}ms " +
                        "max=${warmTotals.max()}ms n=${warmTotals.size}"
                }
                if (recorder != null && observationId != null) {
                    runCatching {
                        recorder.finish(
                            id = observationId,
                            result = ObservationResult.SUCCESS,
                            elapsedMs = (SystemClock.elapsedRealtime() - observationStartedAt)
                                .coerceAtLeast(0L),
                        )
                    }
                    observationFinished = true
                }
            } catch (cancelled: CancellationException) {
                if (recorder != null && !observationFinished && observationId != null) {
                    runCatching {
                        recorder.finish(
                            id = observationId,
                            result = ObservationResult.CANCELLED,
                            elapsedMs = (SystemClock.elapsedRealtime() - observationStartedAt)
                                .coerceAtLeast(0L),
                            errorCategory = "cancelled",
                        )
                    }
                    observationFinished = true
                }
                throw cancelled
            } catch (failure: Throwable) {
                if (recorder != null && !observationFinished && observationId != null) {
                    runCatching {
                        recorder.finish(
                            id = observationId,
                            result = ObservationResult.ERROR,
                            elapsedMs = (SystemClock.elapsedRealtime() - observationStartedAt)
                                .coerceAtLeast(0L),
                            errorCategory = failure.javaClass.simpleName.take(64),
                        )
                    }
                    observationFinished = true
                }
                throw failure
            }
        } finally {
            if (profileOn) {
                runCatching { SpeechCppNative.nativeGgmlProfileSetEnabled(false) }
            }
            speechEngine?.chainLongTextInOneRequest = false
            if (speechEngine != null && SpeechCppNative.available) {
                runCatching {
                    SpeechCppNative.nativeSetEnv("IRODORI_MF_SCHEDULE", null)
                    SpeechCppNative.nativeSetEnv("IRODORI_CODEC_CEILING", null)
                }
            }
            clearBenchThreads(engine)
            engine.close()
        }
        lines
    }

    /**
     * Steps sweep on one loaded model instance: for each step count
     * (0 = model-file default) run [repeats] syntheses and report the median
     * of the repeats after the first, so the first run absorbs any
     * shape/allocation warm-up for that step count. Stage breakdowns come
     * from [SpeechCppIrodoriEngine.lastTimings] when available.
     */
    suspend fun measureStepsSweep(
        engine: TtsEngine,
        baseParams: GenerationParams,
        use53: Boolean,
        threads: Int? = null,
        stepsList: List<Int> = listOf(0, 4, 8, 12, 18),
        repeats: Int = 3,
        batteryTempProvider: () -> String = { "?" },
    ): List<String> {
        // Steps only have meaning for the speech.cpp engine (and there only
        // when the model takes the option). Refuse other engines up front
        // instead of producing meaningless rows.
        if (engine !is SpeechCppIrodoriEngine) {
            return listOf(
                "stepsスイープはspeech.cppエンジン専用です（現在のエンジン: ${engine.id}）",
            )
        }
        return withContext(Dispatchers.Default) {
        val text = if (use53) TEXT_53 else GREETING
        val tag = if (use53) "53字" else "17字"
        val lines = mutableListOf<String>()
        setBenchThreads(engine, threads)
        try {
            for (steps in stepsList) {
                val params = baseParams.copy(steps = steps, seed = 1)
                val totals = mutableListOf<Long>()
                // RTF computed per run (that run's own audio duration), then
                // medianed — never derived from a median total over a
                // possibly different last run's duration.
                val rtfs = mutableListOf<Double>()
                var lastAudioMs = 0L
                var lastTimings: SynthTimings? = null
                repeat(repeats) { i ->
                    val result = engine.synthesize(
                        SynthesisRequest(
                            text = text,
                            voiceCaption = "",
                            styleCaption = "",
                            referenceAudio = null,
                            params = params,
                        ),
                    ) { _, _ -> }
                    lastAudioMs = result.durationMs
                    val t = engine.lastTimings
                    lastTimings = t
                    totals += t.totalMs
                    if (i > 0 && result.durationMs > 0 && t.totalMs > 0) {
                        rtfs += t.totalMs.toDouble() / result.durationMs.toDouble()
                    }
                    if (i == 0) {
                        lines += "model: ${engine.modelInfo}"
                    }
                }
                val measuredTotals = totals.drop(1).filter { it > 0 }
                val median = if (measuredTotals.isNotEmpty()) medianMs(measuredTotals) else 0L
                val medianRtf = if (rtfs.isNotEmpty()) {
                    val sorted = rtfs.sorted()
                    val mid = sorted.size / 2
                    if (sorted.size % 2 == 1) sorted[mid]
                    else (sorted[mid - 1] + sorted[mid]) / 2.0
                } else {
                    Double.NaN
                }
                val rtfText = if (medianRtf.isFinite()) "%.2f".format(medianRtf) else "?"
                lines += "${engine.id} $tag steps=$steps (${if (steps == 0) "model-default" else steps}): " +
                    "medianTotal=${median}ms audio=${lastAudioMs}ms rtf≈$rtfText " +
                    "rss=${rssKiB()}KiB batt=${batteryTempProvider()}C " +
                    "runs=${totals.joinToString(",")}"
                lastTimings?.let { lines += "  stages: ${it.summary(lastAudioMs)}" }
            }
        } finally {
            clearBenchThreads(engine)
            engine.close()
        }
        lines
        }
    }

    private fun setBenchThreads(engine: TtsEngine, threads: Int?) {
        val resolved = threads
            ?: Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        when (engine) {
            is SpeechCppIrodoriEngine -> engine.benchLoadThreads = resolved
            is ZonosEngine -> engine.benchLoadThreads = resolved
            else -> Unit
        }
    }

    private fun clearBenchThreads(engine: TtsEngine) {
        when (engine) {
            is SpeechCppIrodoriEngine -> engine.benchLoadThreads = null
            is ZonosEngine -> engine.benchLoadThreads = null
            else -> Unit
        }
    }

    private fun medianMs(values: List<Long>): Long {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2
        }
    }
}
