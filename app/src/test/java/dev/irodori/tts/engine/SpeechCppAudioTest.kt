package dev.irodori.tts.engine

import dev.irodori.tts.core.ModelPackDefaults
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechCppAudioTest {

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
