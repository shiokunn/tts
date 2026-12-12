package dev.irodori.tts.engine

import dev.irodori.tts.core.LlmModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * DEBUG-ONLY measurement helpers for on-device performance comparison
 * (Standard vs Performance flavors). Delete this file together with
 * ui/screens/BenchmarkScreen.kt to remove the feature entirely.
 *
 * Measurements are taken in-process with wall-clock timestamps around the
 * existing engine/JNI calls, so they do not depend on UI polling.
 */
object BenchmarkRunner {

    private const val GREETING = "こんにちは。今日はいい天気ですね。"
    private const val TEXT_53 =
        "しとしとと雨が降り続く午後でした。小さな少女は急いでいたので、傘を忘れてしまったことに気づきませんでした。"

    /** Cold load + short draft generation through the theme-writing engine. */
    suspend fun measureLlm(
        models: LlmModelManager,
        themeText: ThemeTextEngine,
    ): List<String> = withContext(Dispatchers.Default) {
        val file = models.readyFile()
            ?: return@withContext listOf("LLM: モデルがありません")
        if (!LlmNative.available) return@withContext listOf("LLM: ネイティブ未読込")
        themeText.unload()
        val t0 = System.currentTimeMillis()
        val loadError = LlmNative.nativeLoad(file.absolutePath)
        val loadMs = System.currentTimeMillis() - t0
        if (loadError.isNotEmpty()) return@withContext listOf("LLM load失敗: $loadError")

        var tokens = 0L
        var firstTokenAt = 0L
        val genStart = System.currentTimeMillis()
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
            if (tokens == 0L) firstTokenAt = System.currentTimeMillis()
            tokens++
        }
        val totalMs = System.currentTimeMillis() - genStart
        val firstMs = if (firstTokenAt > 0) firstTokenAt - genStart else -1
        val genMs = (totalMs - firstMs).coerceAtLeast(1)
        val tps = tokens * 1000.0 / genMs
        listOf(
            "LLM load: ${loadMs}ms",
            "LLM draft(短文): total=${totalMs}ms firstToken=${firstMs}ms tokens=$tokens genRate=${"%.1f".format(tps)}tok/s",
            "LLM tag: ${result.globalTagLabel ?: "なし"} / chars=${result.text.length}",
        )
    }

    /** Cold + warm synthesis through a TTS engine with fixed seed. */
    suspend fun measureSpeech(
        engine: TtsEngine,
        params: GenerationParams,
        use53: Boolean,
    ): List<String> = withContext(Dispatchers.Default) {
        val text = if (use53) TEXT_53 else GREETING
        val lines = mutableListOf<String>()
        for ((label, cold) in listOf("cold" to true, "warm" to false)) {
            if (cold) engine.close()
            var loadAt = 0L
            val t0 = System.currentTimeMillis()
            val result = engine.synthesize(
                SynthesisRequest(
                    text = text,
                    voiceCaption = "",
                    styleCaption = "",
                    referenceAudio = null,
                    params = params,
                ),
            ) { progress, _ ->
                if (loadAt == 0L && progress >= 0.07f) {
                    loadAt = System.currentTimeMillis()
                }
            }
            val totalMs = System.currentTimeMillis() - t0
            val loadMs = if (loadAt > 0) loadAt - t0 else -1
            val synthMs = if (loadMs >= 0) (totalMs - loadMs).coerceAtLeast(0) else totalMs
            lines += "${engine.id} ${if (use53) "53字" else "17字"} $label: " +
                "total=${totalMs}ms load≈${loadMs}ms synth≈${synthMs}ms " +
                "audio=${result.durationMs}ms"
        }
        lines
    }
}
