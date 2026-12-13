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

    private val loadMutex = Mutex()
    private val synthesisMutex = Mutex()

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
        runCatching { ensureLoaded { _, _ -> } }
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
                val callback = object : ZonosNative.Callback {
                    override fun onAudio(samples: FloatArray) {
                        writer.write(samples)
                    }
                }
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
                if (status == 1) {
                    if (!currentCoroutineContext().isActive) {
                        throw CancellationException("zonos3 の生成をキャンセルしました")
                    }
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
        val current = handle
        handle = 0L
        if (current != 0L && ZonosNative.available) {
            runCatching { ZonosNative.nativeUnloadModel(current) }
        }
    }

    private suspend fun ensureLoaded(onProgress: (Float, String) -> Unit): Long {
        val existing = synchronized(this) { handle }
        if (existing != 0L) return existing
        return loadMutex.withLock {
            val already = synchronized(this) { handle }
            if (already != 0L) return@withLock already
            val (backbone, codec) = modelFiles()
                ?: error("ZONOS3-Miniのファイルがありません。対応モデルからダウンロードしてください。")
            onProgress(0.01f, "モデルを読み込んでいます")
            val loaded = withContext(Dispatchers.IO) {
                val threads = engineLoadThreads(benchLoadThreads)
                val value = ZonosNative.nativeLoadModel(
                    backbone.absolutePath,
                    codec.absolutePath,
                    threads,
                )
                if (value == 0L) {
                    throw IllegalStateException(
                        ZonosNative.errorMessage("ZONOS3-Miniを読み込めませんでした"),
                    )
                }
                value
            }
            val installed = synchronized(this) {
                if (handle != 0L) {
                    false
                } else {
                    handle = loaded
                    true
                }
            }
            if (!installed) {
                ZonosNative.nativeUnloadModel(loaded)
                error("エンジンが閉じられたためモデルを解放しました")
            }
            onProgress(0.07f, "モデルの準備ができました")
            loaded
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
