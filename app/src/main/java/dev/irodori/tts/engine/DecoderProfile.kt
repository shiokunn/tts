package dev.irodori.tts.engine

import java.io.DataInputStream
import java.io.File
import java.security.MessageDigest

/** Header-only probe. Native layout validation remains authoritative at load time. */
internal data class DecoderProfile(
    val architecture: String,
    val layout: Int,
    val flow: String,
    val steps: Int,
    val w768: Boolean,
) {
    val irodori get() = architecture == "irodori-tts"
    val fixed get() = irodori && flow == "pdd"
    val research get() = irodori && flow == "pdd4"
    val cfg get() = irodori && flow == "rf_velocity"

    companion object {
        fun inspect(file: File): DecoderProfile? = try {
            file.inputStream().buffered(65536).use { Header(DataInputStream(it), file.length()).read() }
        } catch (_: Exception) {
            null
        }
    }
}

private class Header(val input: DataInputStream, val size: Long) {
    private var position = 0L
    private fun advance(n: Long) {
        require(n in 0..(32L * 1024 * 1024 - position))
        position += n
        require(position <= size)
    }
    private fun int(): Int { advance(4); return Integer.reverseBytes(input.readInt()) }
    private fun long(): Long { advance(8); return java.lang.Long.reverseBytes(input.readLong()) }
    private fun count(max: Int) = long().also { require(it in 0L..max.toLong()) }.toInt()
    private fun string(): String {
        val n = count(4096)
        advance(n.toLong())
        return ByteArray(n).also { input.readFully(it) }.decodeToString()
    }
    private fun skip(n: Int) {
        advance(n.toLong())
        var remaining = n
        while (remaining > 0) {
            val skipped = input.skipBytes(remaining)
            require(skipped > 0)
            remaining -= skipped
        }
    }
    private fun skipValues(type: Int, n: Int) {
        when (type) {
            0, 1, 7 -> skip(n)
            2, 3 -> skip(n * 2)
            4, 5, 6 -> skip(n * 4)
            8 -> repeat(n) { skip(count(32 * 1024 * 1024)) }
            10, 11, 12 -> skip(n * 8)
            else -> error("GGUF type")
        }
    }

    fun read(): DecoderProfile {
        require(int() == 0x46554747 && int() in 2..3)
        val tensors = count(100_000)
        val keys = count(32_768)
        val numbers = mutableMapOf<String, Int>()
        var arch = ""
        var flow = ""
        var declared = false
        var rates = false
        repeat(keys) {
            val key = string()
            when (val type = int()) {
                4, 5 -> numbers[key] = int()
                8 -> when (key) {
                    "general.architecture" -> arch = string()
                    "irodori-tts.flow" -> flow = string()
                    else -> skipValues(type, 1)
                }
                9 -> {
                    val item = int()
                    val n = count(2_000_000)
                    when (key) {
                        "irodori-tts.codec.distilled_decoders" -> {
                            require(item == 8 && n <= 64)
                            declared = List(n) { string() }.count { it == "w768-48k" } == 1
                        }
                        "irodori-tts.codec.decoder_rates" -> {
                            require(item == 5 && n <= 32)
                            rates = List(n) { int() } == listOf(12, 10, 8, 2)
                        }
                        else -> skipValues(item, n)
                    }
                }
                else -> skipValues(type, 1)
            }
        }
        val layout = numbers["speech.layout"] ?: 0
        val steps = numbers["irodori-tts.sampler.default_steps"] ?: 0
        val eligible = arch == "irodori-tts" && layout == 6 && declared && rates &&
            flow in setOf("pdd", "meanflow", "rf_velocity") &&
            numbers["speech.sample_rate"] == 48000 && numbers["irodori-tts.latent_dim"] == 32 &&
            numbers["irodori-tts.codec.hop_length"] == 1920
        return DecoderProfile(arch, layout, flow, steps, eligible && checkWeights(tensors, numbers["general.alignment"] ?: 32))
    }

    private fun checkWeights(count: Int, alignment: Int): Boolean {
        require(alignment in 1..65536)
        val schema = mutableListOf<String>()
        var end = 0L
        repeat(count) {
            val name = string()
            val rank = int().also { require(it in 1..4) }
            val dims = List(rank) { long() }
            val type = int()
            val offset = long()
            if (name.startsWith("codec.distilled.w768-48k.")) {
                if (type != 0 || offset < 0 || offset % alignment != 0L || schema.size >= 120) return false
                val bytes = dims.fold(4L) { a, b -> require(b > 0); Math.multiplyExact(a, b) }
                end = maxOf(end, Math.addExact(offset, bytes))
                schema += name + ":" + dims.joinToString(",")
            }
        }
        val data = (position + alignment - 1) / alignment * alignment
        if (schema.size != 120 || end > size - data) return false
        // Sorted name:dimensions of all 120 F32 tensors in the published PDD4 layout-6 model.
        val digest = MessageDigest.getInstance("SHA-256").digest(schema.sorted().joinToString("\n").toByteArray())
        return digest.joinToString("") { "%02x".format(it) } ==
            "663737dbc6136518f4ce51c4bfea8aed934cb516a98a83496425b7128b84634c"
    }
}
