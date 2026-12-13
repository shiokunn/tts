package dev.irodori.tts.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch 3/4: direct-vs-estimated timing parsing and capability parsing. */
class TimingParsingTest {

    @Test
    fun parseDirectTimingOk() {
        val t = parseDirectTiming(
            "state=ok text=0.120 sampling=1.500 codec=0.300 firstAudio=1.900 tokens=42 frames=100 samples=480000",
        )
        assertEquals(120L, t?.textMs)
        assertEquals(1500L, t?.samplingMs)
        assertEquals(300L, t?.codecMs)
        assertEquals(1900L, t?.firstAudioMs)
        assertEquals(42L, t?.tokens)
        assertEquals(100L, t?.frames)
        assertEquals("ok", t?.state)
    }

    @Test
    fun parseDirectTimingNoneIsNull() {
        assertNull(parseDirectTiming("state=none"))
        assertNull(parseDirectTiming(""))
        assertNull(parseDirectTiming("garbage"))
    }

    @Test
    fun parseDirectTimingZeroIsDistinct() {
        val t = parseDirectTiming(
            "state=zero text=0.000000 sampling=0.000000 codec=0.000000 firstAudio=0.000000 tokens=0 frames=0 samples=0",
        )
        assertEquals("zero", t?.state)
        assertEquals(0L, t?.textMs)
    }

    @Test
    fun summaryDistinguishesStates() {
        val ok = SynthTimings(directTextMs = 10, directSamplingMs = 100, directCodecMs = 20,
            directFirstAudioMs = 110, directTokens = 5, directFrames = 9, directState = "ok")
        assertTrue(ok.summary(1000).contains("direct[ok"))
        val zero = SynthTimings(directTextMs = 0, directSamplingMs = 0, directCodecMs = 0,
            directFirstAudioMs = 0, directState = "zero")
        assertTrue(zero.summary(1000).contains("direct[zero"))
        val none = SynthTimings()
        assertTrue(none.summary(1000).contains("direct[none]"))
        val partial = SynthTimings(directTextMs = 0, directSamplingMs = 100, directCodecMs = 20,
            directState = "ok")
        assertTrue(partial.summary(1000).contains("direct[partial"))
    }

    @Test
    fun summaryReportsFailedAttemptsSeparately() {
        val t = SynthTimings(failedMs = 250, failedAttempts = 2, estPrepareMs = 10)
        val s = t.summary(1000)
        assertTrue(s.contains("failed=250ms(x2)"))
        assertTrue(s.contains("est[prep=10ms"))
    }

    @Test
    fun parseCapabilities() {
        val c = parseModelCapabilities(
            "arch=irodori-tts stepsDefault=4 takesSteps=1 takesCfgText=0 takesCfgInstructions=0 " +
                "takesCfgTag=0 takesCfgSpeaker=0 takesCfgVoiceCaption=0 infoKnown=1",
        )
        assertEquals("irodori-tts", c?.architecture)
        assertEquals(4, c?.defaultSteps)
        assertEquals(true, c?.takesSteps)
        assertEquals(false, c?.takesCfgText)
        assertEquals(true, c?.infoKnown)
        assertNull(parseModelCapabilities(""))
    }
}
