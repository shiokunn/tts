package dev.irodori.tts.engine

import android.content.Context
import android.os.Build
import dev.irodori.tts.core.ModelPackManager
import dev.irodori.tts.core.PackState
import java.io.File
import java.security.MessageDigest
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
class SpeechCppIrodoriEngine(
    private val context: Context,
    private val packs: ModelPackManager,
) : TtsEngine {

    override val id: String = "irodori-v5-speechcpp"
    override val label: String = "Irodori v5-Small (speech.cpp CPU)"
    override val isStub: Boolean = false

    private val loadMutex = Mutex()
    private val synthesisMutex = Mutex()
    private val cacheDir = File(context.cacheDir, "speechcpp").apply { mkdirs() }
    private val generatedDir = File(context.filesDir, "generated").apply { mkdirs() }

    @Volatile
    private var handle: Long = 0L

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
        val modelHandle = ensureLoaded(onProgress)
        val sampleRate = SpeechCppNative.nativeSampleRate(modelHandle).let { if (it > 0) it else 48_000 }

        onProgress(0.08f, "参照音声を準備しています")
        val referenceWav = request.referenceAudio?.let { prepareReference(it) }
        val output = File(generatedDir, "irodori_${System.currentTimeMillis()}.wav")
        val writer = MonoWavWriter(output, sampleRate)
        try {
            onProgress(0.12f, "speech.cpp で音声を生成しています")
            val callback = object : SpeechCppNative.Callback {
                override fun onAudio(samples: FloatArray) {
                    writer.write(samples)
                }

                override fun onProgress(done: Double) {
                    val value = (0.12f + done.coerceIn(0.0, 1.0).toFloat() * 0.82f).coerceIn(0f, 0.99f)
                    onProgress(value, "音声を生成しています")
                }
            }

            val status = SpeechCppNative.nativeSynthesize(
                handle = modelHandle,
                text = request.text,
                voiceCaption = request.voiceCaption,
                instructions = request.styleCaption,
                referenceWav = referenceWav?.absolutePath,
                steps = request.params.steps.coerceAtLeast(1),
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
                throw IllegalStateException(
                    SpeechCppNative.errorMessage(
                        "speech.cpp の生成に失敗しました (${SpeechCppNative.statusName(status)})",
                    ),
                )
            }
            val frames = writer.finish()
            check(frames > 0) { "speech.cpp が音声を返しませんでした" }
            onProgress(1f, "完了")
            SynthesisResult(
                file = output,
                sampleRate = sampleRate,
                durationMs = frames * 1000L / sampleRate,
                engineLabel = label,
                isStub = false,
                notes = buildList {
                    add("speech.cpp / CPU (${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"})")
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
        if (current != 0L) {
            runCatching { SpeechCppNative.nativeUnloadModel(current) }
        }
        cacheDir.deleteRecursively()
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
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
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

    private fun prepareReference(file: File): File {
        require(file.isFile) { "参照音声が見つかりません" }
        val hash = sha256(file)
        val out = File(cacheDir, "ref_$hash.wav")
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

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
