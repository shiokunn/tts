package dev.irodori.tts.engine

import android.content.Context
import kotlinx.coroutines.delay

/**
 * Placeholder for the Irodori-TTS v5 ONNX engine.
 *
 * It walks through the real pipeline stages (normalize → tokenize → encode → sample →
 * decode) so the UI, progress reporting and history behave exactly like they will with
 * the real engine, then asks the device TTS for audible output. Every result is marked as
 * a stub in the UI.
 */
class StubIrodoriEngine(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val fallback: SystemTtsEngine,
) : TtsEngine {

    override val id: String = "irodori-stub"
    override val label: String = "Irodori v5 スタブ"
    override val isStub: Boolean = true

    override suspend fun isReady(): Boolean = true

    override suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (Float, String) -> Unit,
    ): SynthesisResult {
        require(request.text.isNotBlank()) { "テキストを入力してください" }

        val stages = listOf(
            0.01f to "テキストを正規化しています",
            0.06f to "Unigramトークナイザで分割しています",
            0.14f to "Voice / Style キャプションをエンコードしています",
            0.22f to "参照音声の条件を準備しています（未実装）",
            0.30f to "拡散サンプリングを実行しています（スタブ）",
            0.72f to "DACVAEで音声にデコードしています（スタブ）",
            0.86f to "WAVを書き出しています",
        )
        val totalTicks = 30
        for (tick in 0..totalTicks) {
            val progress = 0.88f * tick / totalTicks
            val stage = stages.lastOrNull { it.first <= progress }?.second ?: stages.first().second
            onProgress(progress, stage)
            delay(55)
        }

        val spoken = TagText.stripForReading(request.text)
        val readable = if (spoken.isBlank()) request.text.trim() else spoken
        onProgress(0.9f, "スタブ音声を端末TTSで生成しています")
        val result = fallback.synthesize(request.copy(text = readable)) { progress, stage ->
            onProgress(0.9f + progress * 0.09f, stage)
        }
        onProgress(1f, "完了")
        return result.copy(
            engineLabel = label,
            isStub = true,
            notes = listOf(
                "スタブ実装です。音声は端末TTSで生成しており、Irodoriモデルはまだ動いていません。",
                "Voice / Style キャプション、タグ、参照音声はまだ音声に反映されません。",
                "モデルパックを用意したあと、EngineProvider の返却先をONNX実装に差し替えてください。",
            ),
        )
    }
}
