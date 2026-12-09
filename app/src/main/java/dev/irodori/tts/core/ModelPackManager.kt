package dev.irodori.tts.core

import android.content.Context
import android.os.StatFs
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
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
import org.json.JSONObject

sealed interface PackState {
    val isReady: Boolean get() = this is Ready

    data object NotConfigured : PackState
    data object Idle : PackState
    data class Downloading(val downloaded: Long, val total: Long, val bytesPerSecond: Long) : PackState {
        val progress: Float
            get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val progress: Float) : PackState
    data class Extracting(val entries: Int) : PackState
    data class Ready(
        val root: File,
        val sizeBytes: Long,
        val downloadedAt: Long,
        /** The GGUF consumed by speech.cpp, or null for an older ONNX/ZIP pack. */
        val modelFile: File? = null,
    ) : PackState
    data class Failed(val message: String) : PackState
}

/**
 * Downloads the Irodori-TTS v5 GGUF used by speech.cpp.
 *
 * A single `.gguf` is moved into `files/packs/content/`; ZIP packs are still supported
 * for compatibility with the earlier ONNX skeleton. Downloads are resumable through
 * HTTP Range, checked against the published SHA-256, and never bundled in the APK.
 */
class ModelPackManager(
    private val context: Context,
    private val settings: SettingsRepository,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val packsDir = File(context.filesDir, "packs")
    private val contentDir = File(packsDir, "content")
    private val partFile = File(packsDir, "download.part")
    private val partUrlFile = File(packsDir, "download.url")
    private val markerFile = File(packsDir, "ready.json")

    private val _state = MutableStateFlow<PackState>(PackState.Idle)
    val state: StateFlow<PackState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        val root = contentDir
        val files = if (root.isDirectory) {
            root.walkTopDown().filter { it.isFile }.toList()
        } else {
            emptyList()
        }
        val ready = markerFile.exists() && files.isNotEmpty()
        _state.value = when {
            ready -> PackState.Ready(
                root = root,
                sizeBytes = files.sumOf { it.length() },
                downloadedAt = markerFile.lastModified(),
                modelFile = files
                    .filter { it.extension.equals("gguf", ignoreCase = true) }
                    .maxByOrNull { it.lastModified() },
            )
            settings.state.value.packUrl.isBlank() -> PackState.NotConfigured
            else -> PackState.Idle
        }
    }

    fun download(url: String = settings.state.value.packUrl, sha256: String = settings.state.value.packSha256) {
        if (job?.isActive == true) return
        val normalizedUrl = url.trim()
        val normalizedSha = sha256.trim().ifEmpty {
            if (normalizedUrl == ModelPackDefaults.DEFAULT_URL) ModelPackDefaults.DEFAULT_SHA256 else ""
        }
        if (normalizedUrl.isBlank()) {
            _state.value = PackState.Failed("配布元URLが未設定です")
            return
        }
        settings.update { it.copy(packUrl = normalizedUrl, packSha256 = normalizedSha) }
        job = scope.launch {
            try {
                packsDir.mkdirs()
                val expectedBytes = ModelPackDefaults.expectedBytesFor(normalizedUrl)
                ensureFreeSpace(expectedBytes)
                val previousUrl = runCatching { partUrlFile.readText() }.getOrDefault("")
                if (previousUrl != normalizedUrl) {
                    partFile.delete()
                    partUrlFile.writeText(normalizedUrl)
                }
                val existingBytes = if (partFile.exists()) partFile.length() else 0L
                if (expectedBytes <= 0 || existingBytes != expectedBytes) {
                    downloadToPartFile(normalizedUrl, expectedBytes)
                }
                if (expectedBytes > 0 && partFile.length() != expectedBytes) {
                    throw IllegalStateException(
                        "ファイルサイズが一致しません (expected=$expectedBytes, actual=${partFile.length()})",
                    )
                }
                if (normalizedSha.isNotEmpty()) {
                    _state.value = PackState.Verifying(0f)
                    verifySha256(partFile, normalizedSha)
                }
                install(partFile, normalizedUrl)
            } catch (cancel: CancellationException) {
                _state.value = if (settings.state.value.packUrl.isBlank()) {
                    PackState.NotConfigured
                } else {
                    PackState.Idle
                }
            } catch (t: Throwable) {
                _state.value = PackState.Failed(t.message ?: "ダウンロードに失敗しました")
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
        packsDir.deleteRecursively()
        _state.value = if (settings.state.value.packUrl.isBlank()) PackState.NotConfigured else PackState.Idle
    }

    fun dismissError() {
        if (_state.value is PackState.Failed) refresh()
    }

    private fun ensureFreeSpace(expectedBytes: Long) {
        if (expectedBytes <= 0) return
        val existing = if (partFile.exists()) partFile.length() else 0L
        val required = (expectedBytes - existing).coerceAtLeast(0L) + 128L * 1024 * 1024
        val available = StatFs(packsDir.absolutePath).availableBytes
        if (available < required) {
            throw IllegalStateException(
                "空き容量が不足しています（必要 ${formatBytes(required)} / 空き ${formatBytes(available)}）",
            )
        }
    }

    private suspend fun downloadToPartFile(url: String, expectedBytes: Long) {
        val existing = if (partFile.exists()) partFile.length() else 0L
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "IrodoriTTS-Android/0.3")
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
        val total = when {
            length > 0 -> length + start
            expectedBytes > 0 -> expectedBytes
            else -> -1L
        }
        var downloaded = start
        var speed = 0L
        var lastTick = SystemClock.elapsedRealtime()
        var lastBytes = start
        _state.value = PackState.Downloading(downloaded, total, 0)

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
                        _state.value = PackState.Downloading(downloaded, total, speed)
                    }
                }
            }
        }
        connection.disconnect()
        _state.value = PackState.Downloading(downloaded, total, speed)
        if (total > 0 && downloaded < total) {
            throw IllegalStateException("ダウンロードが途中で終了しました ($downloaded/$total)")
        }
    }

    private fun install(downloaded: File, sourceUrl: String) {
        val fileName = sourceUrl.substringAfterLast('/').substringBefore('?').ifBlank { "pack.zip" }
        markerFile.delete()
        if (fileName.endsWith(".zip", ignoreCase = true)) {
            contentDir.deleteRecursively()
            contentDir.mkdirs()
            extractZip(downloaded, contentDir)
        } else {
            contentDir.deleteRecursively()
            contentDir.mkdirs()
            val destination = File(contentDir, fileName)
            if (!downloaded.renameTo(destination)) {
                downloaded.copyTo(destination, overwrite = true)
                downloaded.delete()
            }
        }
        downloaded.delete()
        partUrlFile.delete()
        writeMarker(sourceUrl)
        refresh()
    }

    private fun extractZip(zipFile: File, targetDir: File) {
        val targetPath = targetDir.canonicalPath + File.separator
        var entries = 0
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetPath)) {
                    throw IllegalStateException("不正なZIPエントリ: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { output -> zip.copyTo(output) }
                    entries++
                }
                if (entries % 8 == 0) _state.value = PackState.Extracting(entries)
                zip.closeEntry()
            }
        }
        if (entries == 0) throw IllegalStateException("ZIPにファイルが含まれていません")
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
                    _state.value = PackState.Verifying((totalRead.toFloat() / file.length()).coerceIn(0f, 1f))
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!actual.equals(expected.trim(), ignoreCase = true)) {
            partFile.delete()
            partUrlFile.delete()
            throw IllegalStateException("SHA-256が一致しません (expected=$expected, actual=$actual)")
        }
    }

    private fun writeMarker(sourceUrl: String) {
        runCatching {
            markerFile.writeText(
                JSONObject().apply {
                    put("url", sourceUrl)
                    put("downloadedAt", System.currentTimeMillis())
                    put("modelFile", contentDir.listFiles()?.firstOrNull { it.isFile }?.name.orEmpty())
                }.toString(),
            )
        }
    }

    companion object {
        private fun formatBytes(bytes: Long): String = when {
            bytes >= 1_000_000_000L -> "%.2f GB".format(bytes / 1_000_000_000f)
            bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000f)
            bytes >= 1_000L -> "%.0f KB".format(bytes / 1_000f)
            else -> "$bytes B"
        }
    }
}

object ModelPackDefaults {
    /** Irodori-TTS v5-Small, Q8_0, published by sakasegawa for speech.cpp. */
    const val DEFAULT_URL: String =
        "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF/resolve/main/Irodori-TTS-1.3B-v5-Q8_0.gguf"
    const val DEFAULT_SHA256: String =
        "b7e32a22df96c0de6c720b8f1fefcb44e4f4f2660e8e55d1ca310e703ac6cda7"
    const val EXPECTED_BYTES: Long = 1_658_369_632L
    const val PACK_LABEL: String = "Irodori-TTS v5-Small GGUF (speech.cpp / Q8_0)"
    const val LICENSE: String = "MIT（Irodori-TTS v5-Small / speech.cpp）"

    fun expectedBytesFor(url: String): Long =
        if (url.trim() == DEFAULT_URL) EXPECTED_BYTES else 0L
}
