package dev.irodori.tts.core

import android.content.Context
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
    data class Ready(val root: File, val sizeBytes: Long, val downloadedAt: Long) : PackState
    data class Failed(val message: String) : PackState
}

/**
 * Downloads the converted ONNX model pack from a user supplied URL.
 *
 * The pack can be a single file (e.g. `.zip`, or one `.onnx`) or a zip that is extracted
 * under `files/packs/content/`. Resumable via HTTP Range, optional SHA-256 check.
 *
 * Nothing in the URL is hard-coded: replace it from the settings screen, or change
 * [ModelPackDefaults.DEFAULT_URL] and rebuild.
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
        val ready = markerFile.exists() && root.isDirectory && root.listFiles()?.isNotEmpty() == true
        _state.value = when {
            ready -> PackState.Ready(
                root = root,
                sizeBytes = root.walkTopDown().filter { it.isFile }.sumOf { it.length() },
                downloadedAt = markerFile.lastModified(),
            )
            settings.state.value.packUrl.isBlank() -> PackState.NotConfigured
            else -> PackState.Idle
        }
    }

    fun download(url: String = settings.state.value.packUrl, sha256: String = settings.state.value.packSha256) {
        if (job?.isActive == true) return
        if (url.isBlank()) {
            _state.value = PackState.Failed("配布元URLが未設定です")
            return
        }
        settings.update { it.copy(packUrl = url.trim(), packSha256 = sha256.trim()) }
        job = scope.launch {
            try {
                packsDir.mkdirs()
                val previousUrl = runCatching { partUrlFile.readText() }.getOrDefault("")
                if (previousUrl != url.trim()) {
                    partFile.delete()
                    partUrlFile.writeText(url.trim())
                }
                downloadToPartFile(url.trim())
                val expected = sha256.trim()
                if (expected.isNotEmpty()) {
                    _state.value = PackState.Verifying(0f)
                    verifySha256(partFile, expected)
                }
                install(partFile, url.trim())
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

    private suspend fun downloadToPartFile(url: String) {
        val existing = if (partFile.exists()) partFile.length() else 0L
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "IrodoriTTS-Android/0.1")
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
        val total = if (length > 0) length + start else -1L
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
            downloaded.copyTo(File(contentDir, fileName), overwrite = true)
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
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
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
                }.toString(),
            )
        }
    }
}

object ModelPackDefaults {
    /**
     * Ships empty on purpose: the converted v5/v5-MF ONNX pack does not exist upstream yet.
     * Set this to the release asset / Hugging Face URL once a pack is published, or paste
     * it in 設定 › モデルパック at runtime.
     */
    const val DEFAULT_URL: String = ""
    const val PACK_LABEL: String = "Irodori-TTS v5-Small / v5-Small-MF (ONNX)"
}
