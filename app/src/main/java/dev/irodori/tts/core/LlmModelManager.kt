package dev.irodori.tts.core

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.os.SystemClock
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface LlmModelState {
    data object Missing : LlmModelState
    data class Downloading(val downloaded: Long, val total: Long, val bytesPerSecond: Long) : LlmModelState {
        val progress: Float
            get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    data class Importing(val copied: Long, val total: Long) : LlmModelState {
        val progress: Float
            get() = if (total > 0) (copied.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val progress: Float) : LlmModelState
    data class Ready(val file: File, val sizeBytes: Long) : LlmModelState
    data class Failed(val message: String) : LlmModelState
}

/**
 * Manages the on-device LLM used by the theme-to-draft feature, in its own slot
 * (`files/llm/`) separate from the TTS pack slot. Fixed model: JMingo's
 * Japanese-specialized Gemma-4-E2B GGUF (Q8_0), verified by size + SHA-256.
 */
class LlmModelManager(
    private val context: Context,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.filesDir, "llm")
    private val modelFile = File(dir, FILE_NAME)
    private val partFile = File(dir, "model.part")

    private val _state = MutableStateFlow<LlmModelState>(refreshState())
    val state: StateFlow<LlmModelState> = _state.asStateFlow()

    private var job: Job? = null

    fun readyFile(): File? =
        modelFile.takeIf { it.isFile && it.length() > 1024 * 1024 && hasGgufMagic(it) }

    fun download() {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                dir.mkdirs()
                ensureFreeSpace(SIZE_BYTES)
                downloadResumable()
                if (partFile.length() != SIZE_BYTES) {
                    throw IllegalStateException(
                        "ファイルサイズが一致しません (expected=$SIZE_BYTES, actual=${partFile.length()})",
                    )
                }
                _state.value = LlmModelState.Verifying(0f)
                verifySha256(partFile, SHA256)
                installPart()
            } catch (cancel: CancellationException) {
                refresh()
            } catch (t: Throwable) {
                _state.value = LlmModelState.Failed(t.message ?: "ダウンロードに失敗しました")
            }
        }
    }

    fun import(uri: Uri) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                dir.mkdirs()
                partFile.delete()
                val resolver = context.contentResolver
                var displayName = FILE_NAME
                var totalBytes = -1L
                resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        displayName = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: displayName
                        totalBytes = cursor.getLong(1).takeIf { it > 0 } ?: -1L
                    }
                }
                if (totalBytes > MAX_IMPORT_BYTES) {
                    throw IllegalStateException("ファイルが大きすぎます（${formatBytes(totalBytes)}）")
                }
                ensureFreeSpace(totalBytes)
                val input = resolver.openInputStream(uri)
                    ?: throw IllegalStateException("ファイルを開けませんでした")
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                var lastTick = SystemClock.elapsedRealtime()
                _state.value = LlmModelState.Importing(0, totalBytes)
                input.use { stream ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = stream.read(buffer)
                            if (read < 0) break
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            copied += read
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastTick >= 250) {
                                lastTick = now
                                _state.value = LlmModelState.Importing(copied, totalBytes)
                            }
                        }
                    }
                }
                _state.value = LlmModelState.Importing(copied, totalBytes)
                if (copied < 1024L) {
                    throw IllegalStateException("ファイルが小さすぎます（${formatBytes(copied)}）")
                }
                if (!hasGgufMagic(partFile)) {
                    throw IllegalStateException("GGUFファイルではありません（先頭マジックを確認できません）")
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (displayName.equals(FILE_NAME, ignoreCase = true) &&
                    !sha.equals(SHA256, ignoreCase = true)
                ) {
                    throw IllegalStateException(
                        "SHA-256が一致しません（破損したファイルの可能性があります）",
                    )
                }
                _state.value = LlmModelState.Verifying(1f)
                installPart()
            } catch (cancel: CancellationException) {
                refresh()
            } catch (t: Throwable) {
                partFile.delete()
                _state.value = LlmModelState.Failed(t.message ?: "インポートに失敗しました")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun delete() {
        job?.cancel()
        job = null
        dir.deleteRecursively()
        _state.value = LlmModelState.Missing
    }

    private fun refresh() {
        _state.value = refreshState()
    }

    private fun refreshState(): LlmModelState {
        val ready = readyFile()
        return if (ready != null) {
            LlmModelState.Ready(ready, ready.length())
        } else {
            LlmModelState.Missing
        }
    }

    private fun installPart() {
        if (partFile.renameTo(modelFile)) {
            // installed
        } else {
            partFile.copyTo(modelFile, overwrite = true)
            partFile.delete()
        }
        refresh()
    }

    private suspend fun downloadResumable() {
        val existing = if (partFile.exists()) partFile.length() else 0L
        val connection = (URL(URL_INPUT).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "IrodoriTTS-Android/1.0")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        connection.connect()
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.disconnect()
            throw IllegalStateException("HTTP $code でダウンロードできませんでした")
        }
        val append = code == 206
        var start = if (append) existing else 0L
        if (!append) {
            partFile.delete()
            start = 0L
        }
        val length = connection.contentLengthLong
        val total = if (length > 0) length + start else SIZE_BYTES
        var downloaded = start
        var speed = 0L
        var lastTick = SystemClock.elapsedRealtime()
        var lastBytes = start
        _state.value = LlmModelState.Downloading(downloaded, total, 0)
        connection.inputStream.use { input ->
            FileOutputStream(partFile, append).use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTick >= 250) {
                        speed = ((downloaded - lastBytes) * 1000L / (now - lastTick)).coerceAtLeast(0)
                        lastTick = now
                        lastBytes = downloaded
                        _state.value = LlmModelState.Downloading(downloaded, total, speed)
                    }
                }
            }
        }
        connection.disconnect()
        _state.value = LlmModelState.Downloading(downloaded, total, speed)
        if (total > 0 && downloaded < total) {
            throw IllegalStateException("ダウンロードが途中で終了しました ($downloaded/$total)")
        }
    }

    private fun verifySha256(file: File, expected: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            var totalRead = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                totalRead += read
                if (file.length() > 0) {
                    _state.value = LlmModelState.Verifying((totalRead.toFloat() / file.length()).coerceIn(0f, 1f))
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!actual.equals(expected.trim(), ignoreCase = true)) {
            partFile.delete()
            throw IllegalStateException("SHA-256が一致しません (expected=$expected, actual=$actual)")
        }
    }

    private fun ensureFreeSpace(expectedBytes: Long) {
        if (expectedBytes <= 0) return
        val existing = if (partFile.exists()) partFile.length() else 0L
        val required = (expectedBytes - existing).coerceAtLeast(0L) + 128L * 1024 * 1024
        val available = StatFs(dir.absolutePath).availableBytes
        if (available < required) {
            throw IllegalStateException(
                "空き容量が不足しています（必要 ${formatBytes(required)} / 空き ${formatBytes(available)}）",
            )
        }
    }

    private fun hasGgufMagic(file: File): Boolean = runCatching {
        FileInputStream(file).use { input ->
            input.read() == 0x47 && input.read() == 0x47 && input.read() == 0x55 && input.read() == 0x46
        }
    }.getOrDefault(false)

    companion object {
        const val FILE_NAME = "gemma-4-E2B-it-Japanese-Q8_0.gguf"
        const val SIZE_BYTES = 2_584_629_376L
        const val SHA256 = "35ed630cbf6045e229ec3f2852bbed68605f06958e0d7256318b6e8f55e00873"
        const val URL_INPUT =
            "https://huggingface.co/JMingo/gemma-4-E2B-it-Japanese-GGUF/resolve/main/$FILE_NAME"

        private const val MAX_IMPORT_BYTES = 5_500_000_000L

        private fun formatBytes(bytes: Long): String = when {
            bytes >= 1_000_000_000L -> "%.2f GB".format(bytes / 1_000_000_000f)
            bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000f)
            bytes >= 1_000L -> "%.0f KB".format(bytes / 1_000f)
            else -> "$bytes B"
        }
    }
}
