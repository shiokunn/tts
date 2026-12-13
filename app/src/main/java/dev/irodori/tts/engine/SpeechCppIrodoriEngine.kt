package dev.irodori.tts.engine

import android.content.Context
import android.os.Build
import dev.irodori.tts.core.ModelPackManager
import dev.irodori.tts.core.PackState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Irodori-TTS v5-Small through speech.cpp on the Android CPU backend.
 *
 * The model is one GGUF file managed by [ModelPackManager]. The first synthesis loads it
 * on an IO thread; later syntheses reuse the native handle. Reference recordings are
 * converted to a temporary WAV for speech_voice_add(), while generated audio arrives as
 * float chunks from the C callback and is written as 16-bit mono WAV here.
 */
/**
 * Per-stage wall-clock breakdown of the last synthesis, for benchmarks and
 * the result card. All values are milliseconds except [segmentMs] (per
 * native segment call, including retries) and [firstAudioMs] (synthesis
 * start -> first audio chunk of the first segment, -1 when unknown).
 */
data class SynthTimings(
    val loadMs: Long = 0,
    val refPrepMs: Long = 0,
    /**
     * Estimated first-audio latency: synthesize() entry -> first audio chunk
     * of the first *successful* segment attempt (includes load/ref prep when
     * they happened in this call). Compare with [directFirstAudioMs], whose
     * basis is the native request start.
     */
    val firstAudioMs: Long = -1,
    val segmentMs: List<Long> = emptyList(),
    val totalMs: Long = 0,
    /**
     * ESTIMATED stage split from sampler progress-callback timing:
     * prepare = segment start -> first progress event (text/caption/style
     * encode + duration prediction), sampler = first progress -> progress
     * 1.0 (DiT steps), codec = progress 1.0 -> segment end (codec decode
     * incl. tail handling). Only successful segment attempts contribute;
     * failed/halved attempts are discarded, never mixed in.
     */
    val estPrepareMs: Long = 0,
    val estSamplerMs: Long = 0,
    val estCodecMs: Long = 0,
    /** Per-step durations (progress-event intervals) of the first successful segment. */
    val stepMsFirstSeg: List<Long> = emptyList(),
    /**
     * DIRECT stage timings measured inside speech.cpp (its internal Stats,
     * exposed via the local timing patch as speech_result_timing). Summed
     * over the successful native calls of this synthesis; -1 when the
     * library reports none. Basis for first_audio is the native request
     * start (after Kotlin-side load/ref prep).
     */
    val directTextMs: Long = -1,
    val directSamplingMs: Long = -1,
    val directCodecMs: Long = -1,
    val directFirstAudioMs: Long = -1,
    val directTokens: Long = -1,
    val directFrames: Long = -1,
    /** "ok" | "zero" | "none" — whether direct timings were reported at all. */
    val directState: String = "none",
    /** Time spent in failed/halved/cancelled attempts (excluded from stage aggregates). */
    val failedMs: Long = 0,
    val failedAttempts: Int = 0,
) {
    /** Native synthesis time excluding model load and reference preparation. */
    val synthMs: Long get() = segmentMs.sum()

    fun summary(audioMs: Long): String {
        fun ms(v: Long) = if (v >= 0) "${v}ms" else "?"
        val rtf = if (audioMs > 0) "%.2f".format(synthMs.toDouble() / audioMs) else "?"
        val steps = if (stepMsFirstSeg.isNotEmpty()) {
            " steps1st=[${stepMsFirstSeg.joinToString(",")}]"
        } else {
            ""
        }
        // Partial: some stage reported exactly zero while others measured.
        val partial = directState == "ok" &&
            listOf(directTextMs, directSamplingMs, directCodecMs).any { it == 0L } &&
            listOf(directTextMs, directSamplingMs, directCodecMs).any { it > 0L }
        val directLabel = if (partial) "partial" else directState
        val direct = if (directTextMs >= 0) {
            " direct[$directLabel text=${ms(directTextMs)} samp=${ms(directSamplingMs)} " +
                "codec=${ms(directCodecMs)} first=${ms(directFirstAudioMs)} " +
                "tok=$directTokens frames=$directFrames]"
        } else {
            " direct[$directLabel]"
        }
        val failed = if (failedAttempts > 0) " failed=${failedMs}ms(x$failedAttempts)" else ""
        return "load=${loadMs}ms ref=${refPrepMs}ms firstAudioEst=${ms(firstAudioMs)} " +
            "est[prep=${estPrepareMs}ms samp=${estSamplerMs}ms codec=${estCodecMs}ms]$steps$direct$failed " +
            "segs=${segmentMs.joinToString("+")}ms synth=$synthMs" +
            "ms total=${totalMs}ms rtf(synth)=$rtf"
    }
}

/** Mutable per-attempt timing box fed by the audio/progress callbacks. */
private class SegBox {
    var startNanos: Long = 0
    var firstProgressAt: Long = -1
    var progressDoneAt: Long = -1
    var firstAudioAt: Long = -1
    val progressTimes = mutableListOf<Long>()
}

/**
 * Aggregates estimated stage timings. A box is committed ONLY when its
 * segment attempt succeeds; a failed attempt that is halved and retried
 * contributes nothing, so retry timings never mix into the aggregates.
 */
private class StageCollector(private val totalStartNanos: Long) {
    var prepareMs = 0L
    var samplerMs = 0L
    var codecMs = 0L
    var firstAudioMs = -1L
    var stepMsFirstSeg: List<Long> = emptyList()
    private var committed = 0

    fun commit(box: SegBox, endNanos: Long) {
        if (box.firstProgressAt > 0) {
            prepareMs += (box.firstProgressAt - box.startNanos) / 1_000_000
        }
        if (box.firstProgressAt > 0 && box.progressDoneAt > 0) {
            samplerMs += (box.progressDoneAt - box.firstProgressAt) / 1_000_000
            codecMs += (endNanos - box.progressDoneAt) / 1_000_000
        }
        if (firstAudioMs < 0 && box.firstAudioAt > 0) {
            firstAudioMs = (box.firstAudioAt - totalStartNanos) / 1_000_000
        }
        if (committed == 0 && box.progressTimes.size > 1) {
            stepMsFirstSeg = box.progressTimes.zipWithNext { a, b -> (b - a) / 1_000_000 }
        }
        committed++
    }

    // Failed-attempt time (rejected/halved/cancelled native calls), kept
    // separate from successful-stage aggregates.
    var failedMs = 0L
    var failedAttempts = 0

    fun recordFailure(box: SegBox, endNanos: Long) {
        failedMs += (endNanos - box.startNanos).coerceAtLeast(0) / 1_000_000
        failedAttempts++
    }

    // Direct (in-library) totals over successful native calls; -1 = none yet.
    var directState: String = "none"
    var directTextMs = -1L
    var directSamplingMs = -1L
    var directCodecMs = -1L
    var directFirstAudioMs = -1L
    var directTokens = -1L
    var directFrames = -1L

    fun addDirect(d: DirectTiming) {
        if (directState == "none") directState = d.state
        fun add(cur: Long, v: Long) = if (cur < 0) v else cur + v
        directTextMs = add(directTextMs, d.textMs)
        directSamplingMs = add(directSamplingMs, d.samplingMs)
        directCodecMs = add(directCodecMs, d.codecMs)
        if (directFirstAudioMs < 0) directFirstAudioMs = d.firstAudioMs
        directTokens = add(directTokens, d.tokens)
        directFrames = add(directFrames, d.frames)
    }
}

/**
 * Structured model-kind capabilities reported by the library for the loaded
 * file (parsed from nativeModelInfo). Drives which generation parameters the
 * UI enables and what the engine actually sends.
 */
data class ModelCapabilities(
    val architecture: String = "",
    /** The model file's own steps default; -1 when the file declares none. */
    val defaultSteps: Int = -1,
    val takesSteps: Boolean = false,
    val takesCfgText: Boolean = false,
    val takesCfgInstructions: Boolean = false,
    val takesCfgTag: Boolean = false,
    val takesCfgSpeaker: Boolean = false,
    val takesCfgVoiceCaption: Boolean = false,
    val infoKnown: Boolean = false,
)

internal fun parseModelCapabilities(raw: String): ModelCapabilities? {
    if (raw.isBlank()) return null
    val kv = raw.split(' ').mapNotNull { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) null else part.substring(0, eq) to part.substring(eq + 1)
    }.toMap()
    return ModelCapabilities(
        architecture = kv["arch"].orEmpty(),
        defaultSteps = kv["stepsDefault"]?.toIntOrNull() ?: -1,
        takesSteps = kv["takesSteps"] == "1",
        takesCfgText = kv["takesCfgText"] == "1",
        takesCfgInstructions = kv["takesCfgInstructions"] == "1",
        takesCfgTag = kv["takesCfgTag"] == "1",
        takesCfgSpeaker = kv["takesCfgSpeaker"] == "1",
        takesCfgVoiceCaption = kv["takesCfgVoiceCaption"] == "1",
        infoKnown = kv["infoKnown"] == "1",
    )
}

/** Direct stage timings reported by the library for one native call. */
internal data class DirectTiming(
    val textMs: Long,
    val samplingMs: Long,
    val codecMs: Long,
    val firstAudioMs: Long,
    val tokens: Long,
    val frames: Long,
    /** "ok" | "zero" (reported all-zero) — "none" never reaches this type. */
    val state: String = "ok",
)

/**
 * Parses SpeechCppNative.nativeLastTiming output. Returns null for
 * state=none (no timing reported for the last call — unsupported model or
 * failed before timing fetch) and for malformed input, so stale/zero
 * values are never silently treated as measurements. A reported all-zero
 * result parses with state="zero" and is kept distinct from real zeros
 * via that flag (stage-level partial zeros are derived in the summary).
 */
internal fun parseDirectTiming(raw: String): DirectTiming? {
    if (raw.isBlank()) return null
    val kv = raw.split(' ').mapNotNull { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) null else part.substring(0, eq) to part.substring(eq + 1)
    }.toMap()
    val state = kv["state"] ?: "ok"
    if (state == "none") return null
    fun secs(key: String): Long? = kv[key]?.toDoubleOrNull()?.let { (it * 1000).toLong() }
    fun num(key: String): Long? = kv[key]?.toLongOrNull()
    return DirectTiming(
        textMs = secs("text") ?: return null,
        samplingMs = secs("sampling") ?: return null,
        codecMs = secs("codec") ?: return null,
        firstAudioMs = secs("firstAudio") ?: -1,
        tokens = num("tokens") ?: -1,
        frames = num("frames") ?: -1,
        state = state,
    )
}

class SpeechCppIrodoriEngine(
    private val context: Context,
    private val packs: ModelPackManager,
) : TtsEngine {

    override val id: String = "irodori-v5-speechcpp"
    override val label: String = "Irodori v5-Small (speech.cpp CPU)"
    override val isStub: Boolean = false

    private val loadMutex = Mutex()
    private val synthesisMutex = Mutex()

    /** DEBUG-ONLY (BenchmarkRunner): overrides load thread count; null = auto. */
    @Volatile
    var benchLoadThreads: Int? = null

    /**
     * EXPERIMENT (default OFF, benchmark-only): pass the whole text as one
     * native request so speech.cpp's internal sentence-chaining (prefix/
     * continuation planning) applies, instead of Kotlin 140-char segmentation.
     * Oversize predictions still fall back through the existing -3 halving path.
     * Quality/speed unmeasured — never enable in production blindly.
     */
    @Volatile
    var chainLongTextInOneRequest: Boolean = false
    private val cacheDir = File(context.cacheDir, "speechcpp").apply { mkdirs() }
    private val generatedDir = File(context.filesDir, "generated").apply { mkdirs() }

    @Volatile
    private var handle: Long = 0L

    /** Breakdown of the most recent synthesis; read by BenchmarkRunner and the result notes. */
    @Volatile
    var lastTimings: SynthTimings = SynthTimings()
        private set

    /** Model-kind facts reported by the native library for the loaded file ("" before load). */
    @Volatile
    var modelInfo: String = ""
        private set

    /** Structured form of [modelInfo]; null before load / after close. */
    @Volatile
    var capabilities: ModelCapabilities? = null
        private set

    /** Notified with the new capabilities on load (non-null) and on close (null). */
    @Volatile
    var onCapabilities: ((ModelCapabilities?) -> Unit)? = null

    /**
     * Incremented on every close(); a load that started before a close must
     * not install its handle afterwards (model-switch race).
     */
    @Volatile
    private var loadEpoch = 0L

    override suspend fun preload() {
        if (!SpeechCppNative.available) return
        if (modelFile() == null) return
        runCatching { ensureLoaded { _, _ -> } }
    }

    override suspend fun isReady(): Boolean =
        SpeechCppNative.available && modelFile()?.let { it.isFile && it.length() > 1024L } == true

    override suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (progress: Float, stage: String) -> Unit,
    ): SynthesisResult = synthesisMutex.withLock {
        withContext(Dispatchers.IO) {
        require(SpeechCppNative.available) {
            "speech.cpp ネイティブライブラリを読み込めません: ${SpeechCppNative.loadFailure.orEmpty()}"
        }
        require(request.text.isNotBlank()) { "テキストを入力してください" }
        val totalStart = System.nanoTime()
        val wasLoaded = synchronized(this) { handle } != 0L
        val loadStart = System.nanoTime()
        val modelHandle = ensureLoaded(onProgress)
        val loadMs = if (wasLoaded) 0 else (System.nanoTime() - loadStart) / 1_000_000
        val sampleRate = SpeechCppNative.nativeSampleRate(modelHandle).let { if (it > 0) it else 48_000 }

        onProgress(0.08f, "参照音声を準備しています")
        val refStart = System.nanoTime()
        val referenceWav = request.referenceAudio?.let { prepareReference(it) }
        val refPrepMs = (System.nanoTime() - refStart) / 1_000_000
        val segmentMs = mutableListOf<Long>()
        val collector = StageCollector(totalStart)
        val output = File(generatedDir, "irodori_${System.currentTimeMillis()}.wav")
        val writer = MonoWavWriter(output, sampleRate)
        // speech.cpp rejects a single request whose predicted speech exceeds 60 s,
        // so long prompts are synthesized in sentence-sized segments (all with the
        // same seed) and concatenated into one WAV.
        val segments = if (chainLongTextInOneRequest && request.text.length <= 4000) {
            listOf(request.text)
        } else {
            TextSegmenter.split(request.text)
        }
        try {
            onProgress(0.12f, "speech.cpp で音声を生成しています")
            segments.forEachIndexed { index, segment ->
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("speech.cpp の生成をキャンセルしました")
                }
                val segStart = System.nanoTime()
                synthesizeSegment(
                    modelHandle = modelHandle,
                    segment = segment,
                    request = request,
                    referenceWav = referenceWav?.absolutePath,
                    writer = writer,
                    sampleRate = sampleRate,
                    baseIndex = index.toFloat(),
                    span = 1f,
                    totalSegments = segments.size,
                    onProgress = onProgress,
                    collector = collector,
                )
                segmentMs += (System.nanoTime() - segStart) / 1_000_000
                if (index < segments.lastIndex) {
                    writer.write(FloatArray(sampleRate * 80 / 1000))
                }
            }
            val frames = writer.finish()
            check(frames > 0) { "speech.cpp が音声を返しませんでした" }
            val durationMs = frames * 1000L / sampleRate
            val timings = SynthTimings(
                loadMs = loadMs,
                refPrepMs = refPrepMs,
                firstAudioMs = collector.firstAudioMs,
                segmentMs = segmentMs.toList(),
                totalMs = (System.nanoTime() - totalStart) / 1_000_000,
                estPrepareMs = collector.prepareMs,
                estSamplerMs = collector.samplerMs,
                estCodecMs = collector.codecMs,
                stepMsFirstSeg = collector.stepMsFirstSeg,
                directTextMs = collector.directTextMs,
                directSamplingMs = collector.directSamplingMs,
                directCodecMs = collector.directCodecMs,
                directFirstAudioMs = collector.directFirstAudioMs,
                directTokens = collector.directTokens,
                directFrames = collector.directFrames,
                directState = collector.directState,
                failedMs = collector.failedMs,
                failedAttempts = collector.failedAttempts,
            )
            lastTimings = timings
            onProgress(1f, "完了")
            SynthesisResult(
                file = output,
                sampleRate = sampleRate,
                durationMs = durationMs,
                engineLabel = label,
                isStub = false,
                notes = buildList {
                    add("speech.cpp / CPU (${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"})")
                    add(timings.summary(durationMs))
                    if (modelInfo.isNotBlank()) add("model: $modelInfo")
                    if (segments.size > 1) add("長い文章のため${segments.size}つに分割して生成")
                    runCatching { SpeechCppNative.nativeVersion() }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { add("speech.cpp $it") }
                    if (referenceWav != null) add("参照音声を話者条件に使用")
                    if (request.referenceAudio != null) {
                        add("参照音声は最大120秒に切り詰めて使用")
                    }
                },
            )
        } catch (t: Throwable) {
            writer.abort()
            throw t
        }
        }
    }

    @Synchronized
    override fun cancel() {
        val current = handle
        if (current != 0L) SpeechCppNative.nativeCancel(current)
    }

    override fun close() {
        // 1) Invalidate installs atomically with the epoch bump: a load that
        //    finishes after this point sees the changed epoch inside the same
        //    monitor and discards its handle instead of installing it.
        val stale: Long
        synchronized(this) {
            loadEpoch++
            stale = handle
            handle = 0L
            modelInfo = ""
            capabilities = null
        }
        onCapabilities?.invoke(null)
        // 2) Wait out any in-flight synthesis: it holds synthesisMutex across
        //    the native call, and the JNI handle pointer must not be freed
        //    while a synthesize could still enter native code with it.
        //    Never call close() from inside a synthesis coroutine (deadlock).
        runBlocking { synthesisMutex.withLock { } }
        // 3) Now no thread can be inside nativeSynthesize with `stale`.
        if (stale != 0L) {
            runCatching { SpeechCppNative.nativeUnloadModel(stale) }
        }
        cacheDir.deleteRecursively()
    }

    /**
     * Synthesizes one segment (same seed for every segment of a request) into
     * [writer]. Audio is buffered per segment so a segment rejected as
     * out_of_range can be halved and retried without duplicating audio.
     */
    private suspend fun synthesizeSegment(
        modelHandle: Long,
        segment: String,
        request: SynthesisRequest,
        referenceWav: String?,
        writer: MonoWavWriter,
        sampleRate: Int,
        baseIndex: Float,
        span: Float,
        totalSegments: Int,
        onProgress: (Float, String) -> Unit,
        collector: StageCollector? = null,
    ) {
        // One box per attempt: a failed (halved/retried) attempt's box is
        // discarded, so its timings never mix into the aggregates.
        val box = SegBox().apply { startNanos = System.nanoTime() }
        val chunks = mutableListOf<FloatArray>()
        var firstAudioSent = false
        val callback = object : SpeechCppNative.Callback {
            override fun onAudio(samples: FloatArray) {
                val now = System.nanoTime()
                if (!firstAudioSent) {
                    firstAudioSent = true
                    if (box.firstAudioAt < 0) box.firstAudioAt = now
                }
                chunks += samples
            }

            override fun onProgress(done: Double) {
                val now = System.nanoTime()
                if (box.firstProgressAt < 0) box.firstProgressAt = now
                box.progressTimes += now
                if (done >= 1.0 && box.progressDoneAt < 0) box.progressDoneAt = now
                val fraction = (baseIndex + done.coerceIn(0.0, 1.0).toFloat() * span) /
                    totalSegments.coerceAtLeast(1)
                val value = (0.12f + fraction * 0.82f).coerceIn(0f, 0.99f)
                onProgress(value, "音声を生成しています")
            }
        }
        val status = SpeechCppNative.nativeSynthesize(
            handle = modelHandle,
            text = segment,
            voiceCaption = request.voiceCaption,
            instructions = request.styleCaption,
            referenceWav = referenceWav,
            // 0 = model-file default; JNI does not send the option then.
            steps = request.params.steps.coerceAtLeast(0),
            cfgText = request.params.cfgText,
            cfgVoice = request.params.cfgVoice,
            cfgStyle = request.params.cfgStyle,
            cfgTag = request.params.cfgTag,
            durationScale = request.params.durationScale.coerceAtLeast(0.01f),
            seed = request.params.seed.coerceAtLeast(0).toLong(),
            callback = callback,
        )
        if (status == 1) {
            collector?.recordFailure(box, System.nanoTime())
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("speech.cpp の生成をキャンセルしました")
            }
            throw IllegalStateException(
                SpeechCppNative.errorMessage("speech.cpp の生成がキャンセルされました"),
            )
        }
        if (status != 0) {
            collector?.recordFailure(box, System.nanoTime())
            // out_of_range (-3): predicted duration over the 60 s request limit.
            // Halve the segment and retry each half with the same seed.
            if (status == -3 && segment.length > 48) {
                val halves = TextSegmenter.split(
                    segment,
                    maxChars = (segment.length / 2).coerceAtLeast(24),
                )
                if (halves.size > 1) {
                    val halfSpan = span / halves.size
                    halves.forEachIndexed { halfIndex, half ->
                        if (!currentCoroutineContext().isActive) {
                            throw CancellationException("speech.cpp の生成をキャンセルしました")
                        }
                        synthesizeSegment(
                            modelHandle = modelHandle,
                            segment = half,
                            request = request,
                            referenceWav = referenceWav,
                            writer = writer,
                            sampleRate = sampleRate,
                            baseIndex = baseIndex + halfIndex * halfSpan,
                            span = halfSpan,
                            totalSegments = totalSegments,
                            onProgress = onProgress,
                            collector = collector,
                        )
                        if (halfIndex < halves.lastIndex) {
                            writer.write(FloatArray(sampleRate * 80 / 1000))
                        }
                    }
                    return
                }
            }
            throw IllegalStateException(
                SpeechCppNative.errorMessage(
                    "speech.cpp の生成に失敗しました (${SpeechCppNative.statusName(status)})",
                ),
            )
        }
        // Success: commit this attempt's estimated timings and the direct
        // in-library timings for the native call that just returned.
        val endNanos = System.nanoTime()
        collector?.commit(box, endNanos)
        collector?.let { c ->
            parseDirectTiming(
                runCatching { SpeechCppNative.nativeLastTiming(modelHandle) }
                    .getOrDefault(""),
            )?.let { c.addDirect(it) }
        }
        chunks.forEach { writer.write(it) }
    }

    private suspend fun ensureLoaded(onProgress: (Float, String) -> Unit): Long {
        val existing = synchronized(this) { handle }
        if (existing != 0L) return existing
        return loadMutex.withLock {
            val already = synchronized(this) { handle }
            if (already != 0L) return@withLock already
            val epochAtLoadStart = loadEpoch
            val model = modelFile()
                ?: error("GGUFモデルがありません。設定 › モデル（GGUF）からインポートしてください。")
            onProgress(0.01f, "speech.cpp: モデルを読み込んでいます")
            val loaded = withContext(Dispatchers.IO) {
                val threads = engineLoadThreads(benchLoadThreads)
                val value = SpeechCppNative.nativeLoadModel(model.absolutePath, threads)
                if (value == 0L) {
                    throw IllegalStateException(
                        SpeechCppNative.errorMessage(
                            "GGUFモデルを読み込めませんでした (${SpeechCppNative.statusName(SpeechCppNative.nativeLastStatus())})",
                        ),
                    )
                }
                value
            }
            val infoText = runCatching { SpeechCppNative.nativeModelInfo(loaded) }
                .getOrDefault("")
            val caps = parseModelCapabilities(infoText)
            // Epoch check, handle registration, and capabilities publication
            // in ONE monitor hold: a concurrent close() either happened
            // entirely before (epoch changed -> discard this load) or runs
            // entirely after (it waits the synthesisMutex and unloads the
            // handle installed here). No torn intermediate state.
            val installed = synchronized(this) {
                if (loadEpoch == epochAtLoadStart && handle == 0L) {
                    handle = loaded
                    modelInfo = infoText
                    capabilities = caps
                    true
                } else {
                    false
                }
            }
            if (!installed) {
                SpeechCppNative.nativeUnloadModel(loaded)
                error("エンジンが閉じられたためモデルを解放しました")
            }
            caps?.let { onCapabilities?.invoke(it) }
            onProgress(0.07f, "モデルの準備ができました")
            loaded
        }
    }

    private fun modelFile(): File? = (packs.state.value as? PackState.Ready)?.modelFile

    /**
     * Reference cache keyed by (SHA-256 of the absolute path, modified time,
     * size) — the CoreML runtime's scheme, with a 256-bit path hash instead
     * of a 32-bit one. Replacing a file at the same path changes mtime/size
     * and misses the cache; a re-export preserving both is the accepted risk
     * instead of re-hashing the whole audio file per synthesis.
     *
     * Entries are written to a temp file and atomically renamed into place,
     * validated (RIFF/WAVE header + declared data size vs file length)
     * before a hit is trusted, and pruned to the newest [REF_CACHE_KEEP]
     * entries so stale decodes of replaced files cannot accumulate.
     */
    private fun prepareReference(file: File): File {
        require(file.isFile) { "参照音声が見つかりません" }
        val pathDigest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(file.absolutePath.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val key = pathDigest + "_" + file.lastModified() + "_" + file.length()
        val out = File(cacheDir, "refcache_$key.wav")
        if (isValidCachedWav(out)) {
            out.setLastModified(System.currentTimeMillis()) // LRU touch
            pruneRefCache(except = out)
            return out
        }
        if (out.exists()) out.delete()
        val decoded = AudioPcm.decode(file)
        require(decoded.samples.isNotEmpty()) { "参照音声をPCMに変換できませんでした" }
        val tmp = File(cacheDir, "refcache_$key.wav.tmp-${System.nanoTime()}")
        try {
            val writer = MonoWavWriter(tmp, decoded.sampleRate)
            try {
                writer.write(decoded.samples)
                writer.finish()
            } catch (t: Throwable) {
                writer.abort()
                throw t
            }
            check(isValidCachedWav(tmp)) { "参照音声の変換結果が不正です" }
            if (!tmp.renameTo(out)) {
                tmp.copyTo(out, overwrite = true)
            }
        } finally {
            // On success the temp was renamed/copied away; on any failure
            // path (including validation) it must not linger.
            if (tmp.exists()) tmp.delete()
        }
        pruneRefCache(except = out)
        return out
    }

    /** Header sanity for a cached WAV: RIFF/WAVE magic and data size matching the file length. */
    private fun isValidCachedWav(f: File): Boolean = runCatching {
        if (!f.isFile || f.length() <= 44) return false
        f.inputStream().use { input ->
            val header = ByteArray(44)
            if (input.read(header) < 44) return false
            fun le32(off: Int) = (header[off].toInt() and 0xff) or
                ((header[off + 1].toInt() and 0xff) shl 8) or
                ((header[off + 2].toInt() and 0xff) shl 16) or
                ((header[off + 3].toInt() and 0xff) shl 24)
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val wave = String(header, 8, 4, Charsets.US_ASCII)
            val dataTag = String(header, 36, 4, Charsets.US_ASCII)
            riff == "RIFF" && wave == "WAVE" && dataTag == "data" &&
                f.length() == 44L + le32(40).toLong()
        }
    }.getOrDefault(false)

    /**
     * Strict bound: at most [REF_CACHE_KEEP] validated entries survive,
     * with `except` (just used) always retained and the rest kept by
     * recency (lastModified, refreshed on every hit). Orphaned temp files
     * from interrupted writes are removed too.
     */
    private fun pruneRefCache(except: File) {
        runCatching {
            val files = cacheDir.listFiles { f -> f.name.startsWith("refcache_") } ?: return
            files.filter { it.name.contains(".tmp-") }.forEach { it.delete() }
            val entries = files
                .filter { it.name.endsWith(".wav") && it.absolutePath != except.absolutePath }
                .sortedByDescending { it.lastModified() }
            entries.drop(REF_CACHE_KEEP - 1).forEach { it.delete() }
        }
    }

    private companion object {
        const val REF_CACHE_KEEP = 4
    }
}
