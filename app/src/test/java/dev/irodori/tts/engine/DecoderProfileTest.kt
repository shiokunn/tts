package dev.irodori.tts.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DecoderProfileTest {
    @get:Rule val folder = TemporaryFolder()

    private fun header(file: File, layout: Int, flow: String) {
        val b = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        fun str(value: String) { b.putLong(value.length.toLong()).put(value.toByteArray()) }
        fun number(key: String, value: Int) { str(key); b.putInt(4).putInt(value) }
        b.putInt(0x46554747).putInt(3).putLong(0).putLong(9)
        str("general.architecture"); b.putInt(8); str("irodori-tts")
        str("irodori-tts.flow"); b.putInt(8); str(flow)
        number("speech.layout", layout)
        number("speech.sample_rate", 48000)
        number("irodori-tts.latent_dim", 32)
        number("irodori-tts.codec.hop_length", 1920)
        number("irodori-tts.sampler.default_steps", 4)
        str("irodori-tts.codec.decoder_rates"); b.putInt(9).putInt(5).putLong(4)
        listOf(12, 10, 8, 2).forEach { b.putInt(it) }
        str("irodori-tts.codec.distilled_decoders"); b.putInt(9).putInt(8).putLong(1); str("w768-48k")
        file.writeBytes(b.array().copyOf(b.position()))
    }

    @Test fun declaredDecoderWithoutWeightsIsNotSelectable() {
        val file = folder.newFile("pdd-w768-48k.gguf")
        header(file, 6, "pdd")
        val profile = requireNotNull(DecoderProfile.inspect(file))
        assertEquals(4, profile.steps)
        assertTrue(profile.fixed)
        assertFalse(profile.cfg)
        assertFalse(profile.w768)
        header(file, 5, "pdd4")
        assertTrue(requireNotNull(DecoderProfile.inspect(file)).research)
        file.writeBytes(file.readBytes().dropLast(1).toByteArray())
        assertNull(DecoderProfile.inspect(file))
    }
}
