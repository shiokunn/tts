package dev.irodori.tts.engine

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.IOException

/**
 * Converts the app's reference audio (WAV, m4a, mp3, ...) to mono float PCM.
 *
 * speech.cpp accepts a reference as a WAVE file, so the engine writes this PCM to a
 * temporary 16-bit WAV before calling speech_voice_add(). Keeping the conversion here
 * means the JNI boundary never sees a second large audio copy.
 */
object AudioPcm {

    data class Decoded(val samples: FloatArray, val sampleRate: Int) {
        val durationMs: Long
            get() = if (sampleRate > 0) samples.size * 1000L / sampleRate else 0L
    }

    fun decode(file: File, maxSeconds: Int = 120, checkActive: () -> Unit = {}): Decoded {
        require(maxSeconds > 0)
        checkActive()
        require(file.isFile) { "参照音声が見つかりません: ${file.name}" }
        val wav = try {
            decodeWav(file, maxSeconds, checkActive)
        } catch (_: IOException) {
            null
        }
        if (wav != null && wav.samples.isNotEmpty()) return wav
        checkActive()
        return decodeWithMediaCodec(file, maxSeconds, checkActive)
    }

    private data class WavFormat(
        val formatTag: Int,
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataSize: Long,
    )

    private fun decodeWav(file: File, maxSeconds: Int, checkActive: () -> Unit): Decoded? {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 12) return null
            val header = ByteArray(12)
            raf.readFully(header)
            if (String(header, 0, 4) != "RIFF" || String(header, 8, 4) != "WAVE") return null
            var format: WavFormat? = null
            var position = 12L
            val chunkHeader = ByteArray(8)
            while (position + 8 <= raf.length()) {
                checkActive()
                raf.seek(position)
                raf.readFully(chunkHeader)
                val id = String(chunkHeader, 0, 4)
                val size = leInt(chunkHeader, 4).toLong() and 0xffffffffL
                val body = position + 8
                when (id) {
                    "fmt " -> {
                        val fmt = ByteArray(minOf(size, 64L).toInt())
                        raf.readFully(fmt)
                        if (fmt.size < 16) return null
                        var tag = leShort(fmt, 0)
                        if (tag == 0xFFFE && fmt.size >= 26) tag = leShort(fmt, 24)
                        format = WavFormat(
                            formatTag = tag,
                            channels = leShort(fmt, 2).coerceAtLeast(1),
                            sampleRate = leInt(fmt, 4).coerceAtLeast(1),
                            bitsPerSample = leShort(fmt, 14).coerceAtLeast(8),
                            dataOffset = -1,
                            dataSize = -1,
                        )
                    }
                    "data" -> {
                        val current = format ?: return null
                        format = current.copy(
                            dataOffset = body,
                            dataSize = minOf(size, raf.length() - body),
                        )
                        break
                    }
                }
                position = body + size + (size % 2)
            }
            val f = format ?: return null
            if (f.dataOffset < 0 || f.dataSize <= 0) return null
            if (f.formatTag != 1 && f.formatTag != 3) return null
            if (f.channels !in 1..8) return null
            if (f.bitsPerSample !in setOf(8, 16, 24, 32)) return null

            val bytesPerSample = f.bitsPerSample / 8
            val frameBytes = bytesPerSample * f.channels
            val maxFrames = minOf(f.dataSize / frameBytes, maxSeconds.toLong() * f.sampleRate)
            if (maxFrames == 0L) return null
            require(maxFrames <= Int.MAX_VALUE) { "参照音声が大きすぎます" }
            val out = FloatArray(maxFrames.toInt())
            // Only read complete interleaved frames. Never consume RIFF padding.
            val blockFrames = minOf(out.size, 32 * 1024 / frameBytes)
            val frame = ByteArray(blockFrames * frameBytes)
            raf.seek(f.dataOffset)
            var written = 0
            var cursor = 0
            var available = 0
            while (written < out.size) {
                if (cursor == available) {
                    checkActive()
                    available = minOf(blockFrames, out.size - written) * frameBytes
                    raf.readFully(frame, 0, available)
                    cursor = 0
                }
                var mono = 0f
                for (channel in 0 until f.channels) {
                    val offset = cursor + channel * bytesPerSample
                    val raw = when {
                        f.formatTag == 3 && f.bitsPerSample == 32 ->
                            Float.fromBits(leInt(frame, offset))
                        f.bitsPerSample == 8 ->
                            ((frame[offset].toInt() and 0xff) - 128) / 128f
                        f.bitsPerSample == 16 ->
                            leShort(frame, offset).toShort() / 32768f
                        f.bitsPerSample == 24 -> {
                            val value = (frame[offset].toInt() and 0xff) or
                                ((frame[offset + 1].toInt() and 0xff) shl 8) or
                                ((frame[offset + 2].toInt() and 0xff) shl 16)
                            val signed = if (value and 0x800000 != 0) value or -0x1000000 else value
                            signed / 8388608f
                        }
                        f.bitsPerSample == 32 ->
                            leInt(frame, offset) / 2147483648f
                        else -> 0f
                    }
                    mono += if (raw.isFinite()) raw else 0f
                }
                out[written++] = (mono / f.channels).coerceIn(-1f, 1f)
                cursor += frameBytes
            }
            return Decoded(out, f.sampleRate)
        }
    }

    private fun decodeWithMediaCodec(file: File, maxSeconds: Int, checkActive: () -> Unit): Decoded {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var track = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    track = index
                    inputFormat = candidate
                    break
                }
            }
            if (track < 0 || inputFormat == null) error("音声トラックが見つかりません")
            extractor.selectTrack(track)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: error("音声のMIMEタイプが不明です")
            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val maxFrames = maxSeconds.toLong() * sampleRate
            require(maxFrames <= Int.MAX_VALUE) { "参照音声が大きすぎます" }
            val out = FloatArray(maxFrames.toInt())
            var written = 0

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && written < out.size) {
                checkActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val buffer = checkNotNull(codec.getInputBuffer(index)) { "音声入力バッファを取得できません" }
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val index = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = codec.outputFormat
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    else -> {
                        if (index >= 0) {
                            try {
                                if (info.size > 0) {
                                    val buffer = checkNotNull(codec.getOutputBuffer(index)) { "音声出力バッファを取得できません" }
                                    buffer.limit(info.offset + info.size)
                                    buffer.position(info.offset)
                                    written += appendPcm(buffer, encoding, channels, out, written)
                                }
                            } finally {
                                codec.releaseOutputBuffer(index, false)
                            }
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            if (written == 0) error("参照音声をPCMに変換できませんでした")
            return Decoded(if (written == out.size) out else out.copyOf(written), sampleRate)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private fun bytesPerSample(encoding: Int): Long = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1L
        AudioFormat.ENCODING_PCM_FLOAT -> 4L
        AudioFormat.ENCODING_PCM_32BIT -> 4L
        else -> 2L
    }

    internal fun appendPcm(
        buffer: ByteBuffer,
        encoding: Int,
        channels: Int,
        out: FloatArray,
        start: Int,
    ): Int {
        // Absolute reads from the dequeued range; no buffer survives releaseOutputBuffer.
        val base = buffer.position()
        val order = buffer.order(ByteOrder.LITTLE_ENDIAN)
        val bytesPer = bytesPerSample(encoding).toInt()
        val frames = minOf(buffer.remaining() / bytesPer / channels, out.size - start)
        var written = 0
        for (frame in 0 until frames) {
            var mono = 0f
            for (channel in 0 until channels) {
                val offset = base + (frame * channels + channel) * bytesPer
                val sample = when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT ->
                        ((order.get(offset).toInt() and 0xff) - 128) / 128f
                    AudioFormat.ENCODING_PCM_FLOAT -> order.getFloat(offset)
                    AudioFormat.ENCODING_PCM_32BIT -> order.getInt(offset) / 2147483648f
                    else -> order.getShort(offset) / 32768f
                }
                mono += if (sample.isFinite()) sample else 0f
            }
            out[start + written] = (mono / channels).coerceIn(-1f, 1f)
            written++
        }
        return written
    }

    private fun leShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
}

/** Little-endian 16-bit mono WAV writer with a header patched on finish. */
class MonoWavWriter(private val file: File, private val sampleRate: Int) {

    private val raf: RandomAccessFile
    private val pcmBuffer = ByteArray(32 * 1024)
    private var frames = 0L

    init {
        require(sampleRate > 0) { "invalid sample rate" }
        file.parentFile?.mkdirs()
        raf = RandomAccessFile(file, "rw")
        try {
            raf.setLength(0)
            writeHeader(0)
        } catch (failure: Throwable) {
            runCatching { raf.close() }
            throw failure
        }
    }

    @Synchronized
    fun write(samples: FloatArray) {
        if (samples.isEmpty()) return
        val bytes = pcmBuffer
        var offset = 0
        for (sample in samples) {
            val value = (sample.coerceIn(-1f, 1f) * 32767f).toInt()
            bytes[offset++] = (value and 0xff).toByte()
            bytes[offset++] = ((value shr 8) and 0xff).toByte()
            if (offset == bytes.size) {
                raf.write(bytes)
                offset = 0
            }
        }
        if (offset > 0) raf.write(bytes, 0, offset)
        frames += samples.size
    }

    @Synchronized
    fun finish(): Long {
        raf.use { writeHeader(frames * 2) }
        return frames
    }

    @Synchronized
    fun abort() {
        runCatching { raf.close() }
        file.delete()
    }

    private fun writeHeader(dataBytes: Long) {
        raf.seek(0)
        raf.writeBytes("RIFF")
        raf.writeIntLe((36L + dataBytes).coerceAtMost(0xffffffffL).toInt())
        raf.writeBytes("WAVE")
        raf.writeBytes("fmt ")
        raf.writeIntLe(16)
        raf.writeShortLe(1)
        raf.writeShortLe(1)
        raf.writeIntLe(sampleRate)
        raf.writeIntLe(sampleRate * 2)
        raf.writeShortLe(2)
        raf.writeShortLe(16)
        raf.writeBytes("data")
        raf.writeIntLe(dataBytes.coerceAtMost(0xffffffffL).toInt())
        raf.seek(44L + dataBytes)
    }

    private fun RandomAccessFile.writeIntLe(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }

    private fun RandomAccessFile.writeShortLe(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }
}
