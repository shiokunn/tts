package dev.irodori.tts.engine

import dev.irodori.tts.BuildConfig
import java.io.File

/** Sampling parameters shared by the stub and speech.cpp. */
data class GenerationParams(
    val steps: Int,
    val cfgText: Float,
    val cfgVoice: Float,
    val cfgStyle: Float,
    val cfgTag: Float,
    val durationScale: Float,
    val seed: Int,
)

/**
 * Production load-thread resolution shared by the native engines.
 *
 * On-device measurements (MT6897: 4xA510 cap221 + 4xA715 cap996/1024) found
 * 4 threads fastest for every engine and flavor, with auto (= 8, all cores
 * including the little cluster) slowest — e.g. Performance Irodori 17-char
 * warm median 65,094ms (auto) vs 44,342ms (t=4). The performance flavor
 * therefore defaults to 4; the standard flavor keeps the previous auto
 * behavior unchanged as the compatibility baseline. A benchmark override
 * always wins when present.
 */
internal fun engineLoadThreads(benchOverride: Int?): Int =
    benchOverride?.coerceIn(1, 16)
        ?: if (BuildConfig.FLAVOR == "performance") {
            4
        } else {
            Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        }

/** LLM variant of [engineLoadThreads]: 0 keeps the JNI-side auto choice. */
internal fun llmLoadThreads(): Int =
    if (BuildConfig.FLAVOR == "performance") 4 else 0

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
 * The stub, the device TTS, and the speech.cpp Irodori engine implement this; the
 * selection lives in [EngineProvider] so screens stay engine-agnostic.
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

    /** Asks a running native/device synthesis to stop; a no-op for engines without one. */
    fun cancel() = Unit

    fun close() = Unit
}

/** Strips `[tags]` and `<scoped tags>` so a fallback reader does not pronounce them. */
object TagText {

    private val tagPattern = Regex("\\[[^\\[\\]]*\\]|<[^<>]*>")

    fun stripForReading(text: String): String =
        tagPattern.replace(text, " ").replace(Regex("\\s+"), " ").trim()
}
