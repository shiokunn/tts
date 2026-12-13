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
    val firstAudioMs: Long = -1,
    val segmentMs: List<Long> = emptyList(),
    val totalMs: Long = 0,
    /**
     * Estimated stage split derived from sampler progress-callback timing
     * (speech.cpp's internal Stats are not exposed through the public API):
     * prepare = segment start -> first progress event (text/caption/style
     * encode + duration prediction), sampler = first progress -> progress
     * 1.0 (DiT steps), codec = progress 1.0 -> segment end (codec decode
     * incl. tail handling). Aggregated over all segments of the synthesis.
     */
    val prepareMs: Long = 0,
    val samplerMs: Long = 0,
    val codecMs: Long = 0,
    /** Per-step durations (progress-event intervals) of the first segment only. */
    val stepMsFirstSeg: List<Long> = emptyList(),
) {
    /** Native synthesis time excluding model load and reference preparation. */
    val synthMs: Long get() = segmentMs.sum()

    fun summary(audioMs: Long): String {
        val rtf = if (audioMs > 0) "%.2f".format(synthMs.toDouble() / audioMs) else "?"
        val first = if (firstAudioMs >= 0) "${firstAudioMs}ms" else "?"
        val steps = if (stepMsFirstSeg.isNotEmpty()) {
            " steps1st=[${stepMsFirstSeg.joinToString(",")}]"
        } else {
            ""
        }
        return "load=${loadMs}ms ref=${refPrepMs}ms firstAudio=$first " +
            "prep=$prepareMs sampler=$samplerMs codec=$codecMs$steps " +
            "segs=${segmentMs.joinToString("+")}ms synth=$synthMs" +
            "ms total=${totalMs}ms rtf(synth)=$rtf"
    }
}

/** Mutable per-segment timing collector fed by the audio/progress callbacks. */
private class SegBox {
    var startNanos: Long = 0
    var firstProgressAt: Long = -1
    var progressDoneAt: Long = -1
    var firstAudioAt: Long = -1
    val progressTimes = mutableListOf<Long>()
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
        var firstAudioMs = -1L
        var aggPrepareMs = 0L
        var aggSamplerMs = 0L
        var aggCodecMs = 0L
        var stepMsFirstSeg: List<Long> = emptyList()
        val output = File(generatedDir, "irodori_${System.currentTimeMillis()}.wav")
        val writer = MonoWavWriter(output, sampleRate)
        // speech.cpp rejects a single request whose predicted speech exceeds 60 s,
        // so long prompts are synthesized in sentence-sized segments (all with the
        // same seed) and concatenated into one WAV.
        val segments = TextSegmenter.split(request.text)
        try {
            onProgress(0.12f, "speech.cpp で音声を生成しています")
            segments.forEachIndexed { index, segment ->
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("speech.cpp の生成をキャンセルしました")
                }
                val segStart = System.nanoTime()
                val box = SegBox().apply { startNanos = segStart }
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
                    onFirstAudio = { at ->
                        if (firstAudioMs < 0) {
                            firstAudioMs = (at - segStart) / 1_000_000
                        }
                    },
                    box = box,
                )
                val segEnd = System.nanoTime()
                segmentMs += (segEnd - segStart) / 1_000_000
                if (box.firstProgressAt > 0) {
                    aggPrepareMs += (box.firstProgressAt - segStart) / 1_000_000
                }
                if (box.firstProgressAt > 0 && box.progressDoneAt > 0) {
                    aggSamplerMs += (box.progressDoneAt - box.firstProgressAt) / 1_000_000
                    aggCodecMs += (segEnd - box.progressDoneAt) / 1_000_000
                }
                if (index == 0 && box.progressTimes.size > 1) {
                    stepMsFirstSeg = box.progressTimes.zipWithNext { a, b ->
                        (b - a) / 1_000_000
                    }
                }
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
                firstAudioMs = firstAudioMs,
                segmentMs = segmentMs.toList(),
                totalMs = (System.nanoTime() - totalStart) / 1_000_000,
                prepareMs = aggPrepareMs,
                samplerMs = aggSamplerMs,
                codecMs = aggCodecMs,
                stepMsFirstSeg = stepMsFirstSeg,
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

    @Synchronized
    override fun close() {
        val current = handle
        handle = 0L
        modelInfo = ""
        if (current != 0L) {
            runCatching { SpeechCppNative.nativeUnloadModel(current) }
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
        onFirstAudio: (atNanos: Long) -> Unit = {},
        box: SegBox? = null,
    ) {
        val chunks = mutableListOf<FloatArray>()
        var firstAudioSent = false
        val callback = object : SpeechCppNative.Callback {
            override fun onAudio(samples: FloatArray) {
                val now = System.nanoTime()
                if (!firstAudioSent) {
                    firstAudioSent = true
                    if (box != null && box.firstAudioAt < 0) box.firstAudioAt = now
                    onFirstAudio(now)
                }
                chunks += samples
            }

            override fun onProgress(done: Double) {
                if (box != null) {
                    val now = System.nanoTime()
                    if (box.firstProgressAt < 0) box.firstProgressAt = now
                    box.progressTimes += now
                    if (done >= 1.0 && box.progressDoneAt < 0) box.progressDoneAt = now
                }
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
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("speech.cpp の生成をキャンセルしました")
            }
            throw IllegalStateException(
                SpeechCppNative.errorMessage("speech.cpp の生成がキャンセルされました"),
            )
        }
        if (status != 0) {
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
                            onFirstAudio = onFirstAudio,
                            box = box,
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
        chunks.forEach { writer.write(it) }
    }

    private suspend fun ensureLoaded(onProgress: (Float, String) -> Unit): Long {
        val existing = synchronized(this) { handle }
        if (existing != 0L) return existing
        return loadMutex.withLock {
            val already = synchronized(this) { handle }
            if (already != 0L) return@withLock already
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
            modelInfo = runCatching { SpeechCppNative.nativeModelInfo(loaded) }
                .getOrDefault("")
            val installed = synchronized(this) {
                if (handle != 0L) {
                    false
                } else {
                    handle = loaded
                    true
                }
            }
            if (!installed) {
                SpeechCppNative.nativeUnloadModel(loaded)
                error("エンジンが閉じられたためモデルを解放しました")
            }
            onProgress(0.07f, "モデルの準備ができました")
            loaded
        }
    }

    private fun modelFile(): File? = (packs.state.value as? PackState.Ready)?.modelFile

    /**
     * Reference cache keyed by (absolute path, modified time, size) — the
     * CoreML runtime's scheme. Replacing a file at the same path changes the
     * mtime/size and misses the cache; a re-export with identical mtime+size
     * is the accepted risk instead of re-hashing the whole file per synthesis.
     */
    private fun prepareReference(file: File): File {
        require(file.isFile) { "参照音声が見つかりません" }
        val key = file.absolutePath.hashCode().toUInt().toString(16) +
            "_" + file.lastModified() + "_" + file.length()
        val out = File(cacheDir, "refcache_$key.wav")
        if (out.isFile && out.length() > 44) return out
        val decoded = AudioPcm.decode(file)
        require(decoded.samples.isNotEmpty()) { "参照音声をPCMに変換できませんでした" }
        val writer = MonoWavWriter(out, decoded.sampleRate)
        try {
            writer.write(decoded.samples)
            writer.finish()
        } catch (t: Throwable) {
            writer.abort()
            throw t
        }
        return out
    }
}
