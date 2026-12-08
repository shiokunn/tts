package dev.irodori.tts.core

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.RandomAccessFile

data class WavInfo(val sampleRate: Int, val durationMs: Long)

object FileTools {

    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val name = cursor.getString(index)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "reference"
    }

    fun copyUriToFiles(context: Context, uri: Uri, destDir: File, prefix: String): File {
        destDir.mkdirs()
        val mime = context.contentResolver.getType(uri)
        val extension = extensionFor(mime, displayName(context, uri))
        val dest = File(destDir, "${prefix}_${System.currentTimeMillis()}.$extension")
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: error("選択したファイルを開けませんでした")
        return dest
    }

    private fun extensionFor(mime: String?, name: String): String {
        val fromName = name.substringAfterLast('.', "").lowercase()
        if (fromName in setOf("wav", "mp3", "m4a", "aac", "ogg", "flac", "opus")) return fromName
        return when {
            mime == null -> "audio"
            "wav" in mime -> "wav"
            "mpeg" in mime || "mp3" in mime -> "mp3"
            "mp4" in mime || "m4a" in mime || "aac" in mime -> "m4a"
            "ogg" in mime || "opus" in mime -> "ogg"
            "flac" in mime -> "flac"
            else -> "audio"
        }
    }

    fun durationMs(file: File): Long {
        if (!file.exists()) return 0
        try {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(file.absolutePath)
                val value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val parsed = value?.toLongOrNull() ?: 0
                if (parsed > 0) return parsed
            }
        } catch (_: Throwable) {
            // Fall through to the WAV header parser.
        }
        return probeWav(file)?.durationMs ?: 0
    }

    fun sampleRate(file: File): Int = probeWav(file)?.sampleRate ?: 0

    fun probeWav(file: File): WavInfo? {
        if (!file.exists() || file.length() < 44) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val riff = ByteArray(12)
                raf.readFully(riff)
                if (String(riff, 0, 4) != "RIFF" || String(riff, 8, 4) != "WAVE") return null
                var position = 12L
                var sampleRate = 0
                var byteRate = 0
                var dataSize = 0L
                val chunkHeader = ByteArray(8)
                while (position + 8 <= raf.length()) {
                    raf.seek(position)
                    raf.readFully(chunkHeader)
                    val id = String(chunkHeader, 0, 4)
                    val size = leInt(chunkHeader, 4).toLong() and 0xffffffffL
                    when (id) {
                        "fmt " -> {
                            val fmt = ByteArray(minOf(size, 16L).toInt())
                            raf.readFully(fmt)
                            if (fmt.size >= 12) {
                                sampleRate = leShort(fmt, 4)
                                byteRate = leInt(fmt, 8)
                            }
                        }
                        "data" -> {
                            dataSize = size
                            if (byteRate > 0) break
                        }
                    }
                    position += 8 + size + (size % 2)
                }
                val duration = if (byteRate > 0) dataSize * 1000 / byteRate else 0
                WavInfo(sampleRate = sampleRate, durationMs = duration)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Saves [file] into Music/IrodoriTTS. Returns the display location or null on failure. */
    fun exportToMusic(context: Context, file: File, displayName: String): String? {
        if (!file.exists()) return null
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._\\-]"), "_")
            .ifBlank { "irodori_${System.currentTimeMillis()}.wav" }
            .let { if (it.endsWith(".wav", ignoreCase = true)) it else "$it.wav" }
        val relativePath = "${Environment.DIRECTORY_MUSIC}/IrodoriTTS"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, safeName)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            } ?: run {
                resolver.delete(uri, null, null)
                return null
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "$relativePath/$safeName"
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            null
        }
    }

    private fun leShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
}
