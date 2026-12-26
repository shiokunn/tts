package dev.irodori.tts.engine

import android.content.Context
import android.os.Build
import dev.irodori.tts.core.ModelPackManager
import dev.irodori.tts.core.PackState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * ZONOS3-Mini through CrispASR's zonos3 backend on the Android CPU backend.
 *
 * The model is two files in the pack directory: `backbone-ptq.gguf` (transformer)
 * and `zac-keep2.gguf` (codec, auto-discovered beside the backbone). Synthesis is a
 * single blocking native call with no progress or mid-call cancellation: the cancel
 * flag is checked when it returns, so cancelling takes effect at the next chunk.
 * Reference audio and voice/style captions are not wired for zonos3 yet (its
 * speaker conditioning uses precomputed embeddings); only text and seed are sent.
 */
class ZonosEngine(
    context: Context,
    private val packs: ModelPackManager,
) : TtsEngine {

    override val id: String = "zonos3-mini-crispasr"
    override val label: String = "ZONOS3-Mini (CrispASR)"
    override val isStub: Boolean = false

    // A raw ZONOS handle has no native refcount. Hold this across the entire
    // borrow, including sample-rate lookup and the interval before JNI locks.
    private val synthesisMutex = Mutex()
    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loadEpoch = 0L
    private var retired = 0L

    /** DEBUG-ONLY (BenchmarkRunner): overrides load thread count; null = auto. */
    @Volatile
    var benchLoadThreads: Int? = null

    /** EXPERIMENT (default OFF, benchmark-only): split generate/decode path. */
    @Volatile
    var experimentalSplitDecode: Boolean = false
    private val generatedDir = File(context.filesDir, "generated").apply { mkdirs() }

    @Volatile
    private var handle: Long = 0L

    override suspend fun isReady(): Boolean =
        ZonosNative.available && modelFiles() != null

    override suspend fun preload() {
        if (!ZonosNative.available) return
        if (modelFiles() == null) return
        withContext(Dispatchers.IO) {
            synthesisMutex.withLock {
                runCatching { ensureLoaded { _, _ -> } }
                    .onFailure { if (it is CancellationException) throw it }
            }
        }
    }

    override suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (progress: Float, stage: String) -> Unit,
    ): SynthesisResult = synthesisMutex.withLock {
        withContext(Dispatchers.IO) {
            require(ZonosNative.available) {
                "CrispASR ネイティブライブラリを読み込めません: ${ZonosNative.loadFailure.orEmpty()}"
            }
            require(request.text.isNotBlank()) { "テキストを入力してください" }
            val modelHandle = ensureLoaded(onProgress)
            val sampleRate = ZonosNative.nativeSampleRate(modelHandle).let { if (it > 0) it else 44_100 }

            onProgress(0.12f, "音声を生成しています")
            val output = File(generatedDir, "zonos_${System.currentTimeMillis()}.wav")
            val writer = MonoWavWriter(output, sampleRate)
            try {
                val context = currentCoroutineContext()
                val callback = object : ZonosNative.Callback {
                    override fun onAudio(samples: FloatArray) {
                        context.ensureActive()
                        writer.write(samples)
                    }
                }
                context.ensureActive()
                checkCurrent(modelHandle)
                val status = if (experimentalSplitDecode) {
                    ZonosNative.nativeSynthesizeSplit(
                        handle = modelHandle,
                        text = request.text,
                        seed = request.params.seed.coerceAtLeast(0).toLong(),
                        callback = callback,
                    )
                } else {
                    ZonosNative.nativeSynthesize(
                        handle = modelHandle,
                        text = request.text,
                        seed = request.params.seed.coerceAtLeast(0).toLong(),
                        callback = callback,
                    )
                }
                context.ensureActive()
                checkCurrent(modelHandle)
                if (status == 1) {
                    throw IllegalStateException(
                        ZonosNative.errorMessage("zonos3 の生成がキャンセルされました"),
                    )
                }
                if (status != 0) {
                    throw IllegalStateException(
                        ZonosNative.errorMessage("zonos3 の生成に失敗しました"),
                    )
                }
                val frames = writer.finish()
                check(frames > 0) { "zonos3 が音声を返しませんでした" }
                onProgress(1f, "完了")
                SynthesisResult(
                    file = output,
                    sampleRate = sampleRate,
                    durationMs = frames * 1000L / sampleRate,
                    engineLabel = label,
                    isStub = false,
                    notes = buildList {
                        add("CrispASR / zonos3（CPU、${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"}）")
                        if (request.referenceAudio != null) {
                            add("参照音声は未使用（ZONOS3-Mini）")
                        }
                        if (request.voiceCaption.isNotBlank() || request.styleCaption.isNotBlank()) {
                            add("キャプションは未使用（ZONOS3-Mini）")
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
        if (current != 0L && ZonosNative.available) ZonosNative.nativeCancel(current)
    }

    @Synchronized
    override fun close() {
        loadEpoch++
        val current = handle
        handle = 0L
        if (current != 0L) {
            retired = current
            ZonosNative.nativeCancel(current)
            closeScope.launch { synthesisMutex.withLock { drainRetired() } }
        }
    }

    @Synchronized
    private fun checkCurrent(borrowed: Long) {
        if (borrowed != handle) throw CancellationException("ZONOS3-Miniのモデルが変更されました")
    }

    // Only called on IO while holding synthesisMutex. A queued load may win
    // the mutex before the close job; either must free the previous model first.
    private fun drainRetired() {
        val stale = synchronized(this) { retired.also { retired = 0L } }
        if (stale != 0L) ZonosNative.nativeUnloadModel(stale)
    }

    private suspend fun ensureLoaded(onProgress: (Float, String) -> Unit): Long {
        val epoch = synchronized(this) {
            if (handle != 0L) return handle
            loadEpoch
        }
        drainRetired()
        currentCoroutineContext().ensureActive()
        val (backbone, codec) = modelFiles()
            ?: error("ZONOS3-Miniのファイルがありません。対応モデルからダウンロードしてください。")
        onProgress(0.01f, "モデルを読み込んでいます")
        val loaded = ZonosNative.nativeLoadModel(
            backbone.absolutePath, codec.absolutePath, engineLoadThreads(benchLoadThreads),
        )
        check(loaded != 0L) { ZonosNative.errorMessage("ZONOS3-Miniを読み込めませんでした") }
        var installed = false
        try {
            currentCoroutineContext().ensureActive()
            synchronized(this) {
                if (epoch != loadEpoch) throw CancellationException("ZONOS3-Miniのモデルが変更されました")
                handle = loaded
                installed = true
            }
            onProgress(0.07f, "モデルの準備ができました")
            return loaded
        } finally {
            if (!installed) ZonosNative.nativeUnloadModel(loaded)
        }
    }

    /** Backbone + codec pair from the installed pack, or null when incomplete. */
    private fun modelFiles(): Pair<File, File>? {
        val root = (packs.state.value as? PackState.Ready)?.root ?: return null
        val backbone = File(root, BACKBONE_NAME)
        val codec = File(root, CODEC_NAME)
        return if (backbone.isFile && codec.isFile) backbone to codec else null
    }

    companion object {
        const val BACKBONE_NAME = "backbone-ptq.gguf"
        const val CODEC_NAME = "zac-keep2.gguf"

        /** True when [root] holds the complete ZONOS3-Mini file pair. */
        fun hasModelFiles(root: File): Boolean =
            File(root, BACKBONE_NAME).isFile && File(root, CODEC_NAME).isFile
    }
}
