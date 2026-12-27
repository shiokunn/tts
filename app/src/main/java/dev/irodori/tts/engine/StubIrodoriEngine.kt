package dev.irodori.tts.engine

import android.content.Context

/**
 * Placeholder used when no speech.cpp GGUF is ready.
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
    override val label: String = "端末TTS（簡易読み上げ）"
    override val isStub: Boolean = true

    override suspend fun isReady(): Boolean = true

    override suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (Float, String) -> Unit,
    ): SynthesisResult {
        require(request.text.isNotBlank()) { "テキストを入力してください" }

        val spoken = TagText.stripForReading(request.text)
        val readable = if (spoken.isBlank()) request.text.trim() else spoken
        val result = fallback.synthesize(request.copy(text = readable), onProgress)
        onProgress(1f, "完了")
        return result.copy(
            engineLabel = label,
            isStub = true,
            notes = listOf(
                "音声は端末TTSで生成しています。",
                "Voice / Style キャプション、タグ、参照音声はまだ音声に反映されません。",
                "GGUFモデルを取得すると speech.cpp エンジンに切り替わります。",
            ),
        )
    }
}
