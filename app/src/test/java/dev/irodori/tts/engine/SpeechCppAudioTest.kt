package dev.irodori.tts.engine

import android.media.AudioFormat
import dev.irodori.tts.core.ModelPackDefaults
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechCppAudioTest {
    @Test
    fun referenceDecodePreservesBlockEdgesAndStopsAtLimit() {
        val file = File.createTempFile("irodori-decode", ".wav")
        try {
            val samples = FloatArray(48_010) { ((it % 251) - 125) / 125f }
            val writer = MonoWavWriter(file, 48_000)
            writer.write(samples)
            writer.finish()
            val decoded = AudioPcm.decode(file, maxSeconds = 1)
            assertEquals(48_000, decoded.sampleRate)
            assertEquals(1000L, decoded.durationMs)
            assertArrayEquals(FloatArray(48_000) { (samples[it] * 32767f).toInt() / 32768f }, decoded.samples, 0f)
        } finally {
            file.delete()
        }
    }

    @Test(expected = CancellationException::class)
    fun cancelledWavDecodeDoesNotRetryWithPlatformDecoder() {
        val file = File.createTempFile("irodori-cancel", ".wav")
        try {
            val writer = MonoWavWriter(file, 48_000)
            writer.write(FloatArray(48_000))
            writer.finish()
            var checks = 0
            AudioPcm.decode(file) { if (++checks == 4) throw CancellationException() }
        } finally {
            file.delete()
        }
    }

    @Test
    fun directStereoPcmRespectsBufferOffsetAndDestinationCapacity() {
        val input = ByteBuffer.allocateDirect(19).order(ByteOrder.LITTLE_ENDIAN)
        input.position(3)
        for (sample in listOf(-32768, 0, 16384, 16384, 32767, 32767)) input.putShort(sample.toShort())
        input.limit(input.position())
        input.position(3)
        val output = floatArrayOf(1f, 0f, 0f)
        assertEquals(2, AudioPcm.appendPcm(input, AudioFormat.ENCODING_PCM_16BIT, 2, output, 1))
        assertArrayEquals(floatArrayOf(1f, -0.5f, 0.5f), output, 0f)
        assertEquals(3, input.position())
    }

    @Test
    fun floatPcmSilencesNonFiniteSamplesAndSkipsIncompleteFrames() {
        val input = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
        input.putFloat(Float.NaN).putFloat(0.75f)
        input.position(0)
        val output = FloatArray(3) { 1f }
        assertEquals(2, AudioPcm.appendPcm(input, AudioFormat.ENCODING_PCM_FLOAT, 1, output, 0))
        assertArrayEquals(floatArrayOf(0f, 0.75f, 1f), output, 0f)
    }

    @Test
    fun monoWavWriterPreservesSamplesAcrossBlocksAndShortWrites() {
        val file = File.createTempFile("irodori-blocks", ".wav")
        try {
            val writer = MonoWavWriter(file, 48_000)
            val samples = FloatArray(32_769) { if (it % 2 == 0) 1f else -1f }
            writer.write(samples)
            writer.write(floatArrayOf())
            writer.write(floatArrayOf(0f, 0.5f))
            assertEquals(32_771L, writer.finish())
            val wav = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(65_542, wav.getInt(40))
            wav.position(44)
            repeat(samples.size) { assertEquals(if (it % 2 == 0) 32767 else -32767, wav.short.toInt()) }
            assertEquals(0, wav.short.toInt())
            assertEquals(16383, wav.short.toInt())
            assertEquals(0, wav.remaining())
        } finally {
            file.delete()
        }
    }

    @Test
    fun monoWavWriterPatchesHeaderAndPayload() {
        val file = File.createTempFile("irodori-wav-test", ".wav")
        try {
            val writer = MonoWavWriter(file, 48_000)
            writer.write(floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f))
            assertEquals(5L, writer.finish())

            val bytes = file.readBytes()
            assertEquals("RIFF", String(bytes, 0, 4))
            assertEquals("WAVE", String(bytes, 8, 4))
            assertEquals("data", String(bytes, 36, 4))
            val little = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(36 + 10, little.getInt(4))
            assertEquals(48_000, little.getInt(24))
            assertEquals(10, little.getInt(40))
            assertEquals(44 + 10, bytes.size)
            assertEquals(-32767, little.getShort(44).toInt())
            assertEquals(32767, little.getShort(52).toInt())
        } finally {
            file.delete()
        }
    }

    @Test
    fun defaultGgufMatchesPublishedMetadata() {
        assertEquals(1_658_369_632L, ModelPackDefaults.EXPECTED_BYTES)
        assertEquals(64, ModelPackDefaults.DEFAULT_SHA256.length)
        assertEquals(
            ModelPackDefaults.EXPECTED_BYTES,
            ModelPackDefaults.expectedBytesFor(ModelPackDefaults.DEFAULT_URL),
        )
        assertEquals(0L, ModelPackDefaults.expectedBytesFor("https://example.com/other.gguf"))
        assertTrue(ModelPackDefaults.DEFAULT_URL.endsWith(".gguf"))
    }

    @Test
    fun knownGgufMetadataMatchesPublishedVariants() {
        val q8 = ModelPackDefaults.knownFor("Irodori-TTS-1.3B-v5-Q8_0.gguf")
        assertNotNull(q8)
        assertEquals(ModelPackDefaults.DEFAULT_SHA256, q8?.sha256)
        assertEquals(ModelPackDefaults.EXPECTED_BYTES, q8?.sizeBytes)
        assertEquals(5, ModelPackDefaults.KNOWN_GGUFS.size)
        assertNotNull(ModelPackDefaults.knownFor("irodori-tts-1.3b-v5-q4_k.GGUF"))
        assertNull(ModelPackDefaults.knownFor("some-other-model.gguf"))
    }
}
