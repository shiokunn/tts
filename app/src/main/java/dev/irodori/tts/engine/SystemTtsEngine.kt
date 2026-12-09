package dev.irodori.tts.engine

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.irodori.tts.core.FileTools
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Guaranteed audio path: Android's on-device TTS writes a WAV file.
 *
 * This is what makes the app usable before the Irodori GGUF model exists. It is always
 * reported as a stub in the UI.
 */
class SystemTtsEngine(private val context: Context) : TtsEngine {

    override val id: String = "system-tts"
    override val label: String = "端末TTS（簡易読み上げ）"
    override val isStub: Boolean = true

    private var tts: TextToSpeech? = null
    private var initStarted = false
    private val ready = CompletableDeferred<Boolean>()

    // TextToSpeech must be created on a thread with a Looper (the main thread).
    private fun ensureInit() {
        if (initStarted) return
        initStarted = true
        lateinit var created: TextToSpeech
        created = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = runCatching { created.setLanguage(Locale.JAPANESE) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    runCatching { created.language = Locale.getDefault() }
                }
                ready.complete(true)
            } else {
                ready.complete(false)
            }
        }
        tts = created
    }

    override suspend fun isReady(): Boolean = withContext(Dispatchers.Main) {
        ensureInit()
        withTimeoutOrNull(15_000) { ready.await() } ?: false
    }

    override suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (Float, String) -> Unit,
    ): SynthesisResult = withContext(Dispatchers.Main) {
        if (!isReady()) {
            throw IllegalStateException(
                "端末の音声合成エンジンを初期化できませんでした。端末設定の「テキスト読み上げ」を確認してください。",
            )
        }
        val text = TagText.stripForReading(request.text).ifBlank { request.text.trim() }
        if (text.isEmpty()) throw IllegalArgumentException("読み上げるテキストが空です")

        val instance = tts ?: throw IllegalStateException("端末TTSが利用できません")
        val outputDir = File(context.filesDir, "out").apply { mkdirs() }
        val output = File(outputDir, "tts_${System.currentTimeMillis()}.wav")
        val utteranceId = "irodori_${System.currentTimeMillis()}"

        onProgress(0.1f, "端末TTSで読み上げを準備しています")
        val completed = withTimeout(180_000) {
            suspendCancellableCoroutine<Boolean> { continuation ->
                instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utterance: String?) = Unit

                    override fun onDone(utterance: String?) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utterance: String?) {
                        if (continuation.isActive) continuation.resume(false)
                    }

                    override fun onError(utterance: String?, errorCode: Int) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                })
                continuation.invokeOnCancellation { runCatching { instance.stop() } }
                val params = Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                }
                val started = runCatching {
                    instance.synthesizeToFile(text, params, output, utteranceId)
                }.getOrDefault(TextToSpeech.ERROR)
                if (started != TextToSpeech.SUCCESS && continuation.isActive) {
                    continuation.resume(false)
                }
            }
        }
        if (!completed || !output.exists() || output.length() < 44) {
            output.delete()
            throw IllegalStateException("端末TTSで音声を生成できませんでした（日本語音声データ未インストールの可能性）")
        }

        onProgress(0.95f, "端末TTSの音声を確認しています")
        val duration = FileTools.durationMs(output)
        SynthesisResult(
            file = output,
            sampleRate = FileTools.sampleRate(output),
            durationMs = if (duration > 0) duration else 0,
            engineLabel = label,
            isStub = true,
            notes = listOf("端末内蔵のTTSで読み上げています。Irodoriモデルの声ではありません。"),
        )
    }

    override fun close() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }
}
