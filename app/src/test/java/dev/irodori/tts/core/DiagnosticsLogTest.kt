package dev.irodori.tts.core

import dev.irodori.tts.engine.GenerationParams
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsLogTest {

    @Test
    fun eventIncludesSelectedAndActualEngineCodecReasonTimingsAndMemory() {
        val event = DiagnosticsEvent(
            timestampMs = 1_700_000_000_000L,
            kind = "generation.success",
            selectedEngine = "Default Irodori",
            actualEngine = "端末TTS",
            codec = "Original",
            modelInfo = "speech.cpp (model.gguf)",
            params = GenerationParams(
                steps = 0,
                cfgText = 3f,
                cfgVoice = 3f,
                cfgStyle = 5f,
                cfgTag = 5f,
                durationScale = 1f,
                seed = 42,
            ),
            timings = listOf("load=10ms total=120ms rtf(synth)=0.50"),
            rtf = "0.50",
            memory = "rss=100MB, peak=120MB",
            fallbackReason = "Irodoriモデル未準備またはネイティブ未読込のため端末TTSへフォールバック",
        )
        val text = DiagnosticsFormatter.format(event)
        assertTrue(text.contains("selected_engine=Default Irodori"))
        assertTrue(text.contains("actual_engine=端末TTS"))
        assertTrue(text.contains("codec=Original"))
        assertTrue(text.contains("model_info=speech.cpp (model.gguf)"))
        assertTrue(text.contains("steps:0"))
        assertTrue(text.contains("load=10ms"))
        assertTrue(text.contains("rtf=0.50"))
        assertTrue(text.contains("memory=rss=100MB"))
        assertTrue(text.contains("fallback_reason="))
        // The diagnostics event type has no field for prose/voice/reference content.
        assertFalse(text.contains("本文の内容"))
    }

    @Test
    fun errorEventRecordsErrorWithoutPersonalData() {
        val event = DiagnosticsEvent(
            timestampMs = 1_700_000_000_000L,
            kind = "generation.error",
            selectedEngine = "Default Irodori",
            actualEngine = "error",
            codec = "Original",
            modelInfo = "speech.cpp (model.gguf)",
            error = "IllegalStateException: native failed",
        )
        val text = DiagnosticsFormatter.format(event)
        assertTrue(text.contains("generation.error"))
        assertTrue(text.contains("error=IllegalStateException: native failed"))
    }

    @Test
    fun extractRtfFromEngineNotes() {
        val notes = listOf(
            "load=10ms total=120ms rtf(synth)=0.42",
        )
        assertTrue(DiagnosticsFormatter.extractRtf(notes) == "0.42")
        assertTrue(DiagnosticsFormatter.extractRtf(emptyList()) == "?")
    }
}
