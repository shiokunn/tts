package dev.irodori.tts.engine

import java.io.File

/** Sampling parameters that the real ONNX engine will consume. */
data class GenerationParams(
    val steps: Int,
    val cfgText: Float,
    val cfgVoice: Float,
    val cfgStyle: Float,
    val cfgTag: Float,
    val durationScale: Float,
    val seed: Int,
)

data class SynthesisRequest(
    val text: String,
    val voiceCaption: String,
    val styleCaption: String,
    val referenceAudio: File?,
    val params: GenerationParams,
)

data class SynthesisResult(
    val file: File,
    val sampleRate: Int,
    val durationMs: Long,
    val engineLabel: String,
    val isStub: Boolean,
    val notes: List<String> = emptyList(),
)

/**
 * Everything the UI knows about a speech engine.
 *
 * The stub and the device TTS implement this today; the ONNX Runtime engine will be one
 * more implementation, selected in [EngineProvider], without touching the screens.
 */
interface TtsEngine {

    val id: String

    /** Short Japanese name shown in the result card and history. */
    val label: String

    /** True while the audio is not produced by the Irodori model itself. */
    val isStub: Boolean

    suspend fun isReady(): Boolean

    /**
     * Produces a 48 kHz mono WAV (the real engine) or a device-generated WAV (the stub).
     * [onProgress] receives 0..1 and a Japanese stage description.
     */
    suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (progress: Float, stage: String) -> Unit,
    ): SynthesisResult

    fun close() = Unit
}

/** Strips `[tags]` and `<scoped tags>` so a fallback reader does not pronounce them. */
object TagText {

    private val tagPattern = Regex("\\[[^\\[\\]]*\\]|<[^<>]*>")

    fun stripForReading(text: String): String =
        tagPattern.replace(text, " ").replace(Regex("\\s+"), " ").trim()
}
