package dev.irodori.tts.core

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.os.SystemClock
import dev.irodori.tts.engine.ZonosEngine
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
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
    data class Downloading(
        val downloaded: Long,
        val total: Long,
        val bytesPerSecond: Long,
        val fileName: String = "",
    ) : PackState {
        val progress: Float
            get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    /** Copying a user-picked GGUF from device storage into the app (import flow). */
    data class Importing(val copied: Long, val total: Long) : PackState {
        val progress: Float
            get() = if (total > 0) (copied.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val progress: Float) : PackState
    data class Extracting(val entries: Int) : PackState
    data class Ready(
        val root: File,
        val sizeBytes: Long,
        val downloadedAt: Long,
        /** The active speech.cpp GGUF (retained models may also be present). */
        val modelFile: File? = null,
        /** True when the ZONOS3-Mini pair is the active model. */
        val activeIsZonos: Boolean = false,
    ) : PackState {
        /** User-facing name of the active model. */
        val displayName: String
            get() = if (activeIsZonos) "ZONOS3-Mini" else modelFile?.name ?: "—"
    }
    data class Failed(val message: String) : PackState
}

/**
 * Manages the Irodori-TTS v5 GGUF used by speech.cpp.
 *
 * The primary path is import: the user picks a `.gguf` file from device storage, it is
 * copied into `files/packs/content/`, and its GGUF magic plus (for the published
 * quantizations) SHA-256 are verified. The APK bundles no model.
 *
 * The older HTTP download / ZIP-pack path is kept only for compatibility with the
 * earlier ONNX skeleton; the settings UI no longer downloads directly.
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
        // Models are retained side by side; switching only changes the active
        // selection persisted in ready.json (no re-download needed).
        val ggufs = if (root.isDirectory) {
            root.listFiles()?.filter {
                it.isFile && it.extension.equals("gguf", ignoreCase = true)
            }.orEmpty()
        } else {
            emptyList()
        }
        val zonosPair = ggufs.any { it.name == ZonosEngine.BACKBONE_NAME } &&
            ggufs.any { it.name == ZonosEngine.CODEC_NAME }
        val speechFiles = ggufs.filter {
            it.name != ZonosEngine.BACKBONE_NAME && it.name != ZonosEngine.CODEC_NAME
        }
        val markerActive = readMarkerActive()
        val activeIsZonos = when {
            markerActive == ACTIVE_ZONOS -> zonosPair
            markerActive != null -> false
            // Legacy marker (no active recorded): pair-only installs are ZONOS.
            else -> zonosPair && speechFiles.isEmpty()
        }
        val activeSpeech = speechFiles.firstOrNull { it.name == markerActive }
            ?: speechFiles.maxByOrNull { it.lastModified() }
        _state.value = when {
            ggufs.isNotEmpty() -> PackState.Ready(
                root = root,
                sizeBytes = ggufs.sumOf { it.length() },
                downloadedAt = markerFile.lastModified().takeIf { it > 0 }
                    ?: ggufs.maxOf { it.lastModified() },
                modelFile = activeSpeech,
                activeIsZonos = activeIsZonos,
            )
            settings.state.value.packUrl.isBlank() -> PackState.NotConfigured
            else -> PackState.Idle
        }
    }

    /** Makes an already-downloaded model active without downloading again. */
    fun activateDownloadable(model: ModelPackDefaults.DownloadableModel) {
        val root = contentDir
        val present = if (model.companion != null) {
            File(root, ZonosEngine.BACKBONE_NAME).isFile && File(root, ZonosEngine.CODEC_NAME).isFile
        } else {
            File(root, model.fileName).isFile
        }
        if (!present) return
        persistActive(if (model.companion != null) ACTIVE_ZONOS else model.fileName, model.url)
        refresh()
    }

    /** Deletes one retained model (a pair for ZONOS3-Mini), keeping the others. */
    fun deleteDownloadable(model: ModelPackDefaults.DownloadableModel) {
        job?.cancel()
        job = null
        if (model.companion != null) {
            deleteModelFiles(setOf(ZonosEngine.BACKBONE_NAME, ZonosEngine.CODEC_NAME))
        } else {
            deleteModelFiles(setOf(model.fileName))
        }
    }

    private fun deleteModelFiles(names: Set<String>) {
        val wasActive = names.any { name ->
            val active = readMarkerActive()
            name == active || (ACTIVE_ZONOS == active && name in ZONOS_NAMES)
        }
        names.forEach { File(contentDir, it).delete() }
        if (wasActive) {
            // Fall back to another retained model, if any.
            val remaining = contentDir.listFiles()?.filter {
                it.isFile && it.extension.equals("gguf", ignoreCase = true)
            }.orEmpty()
            val pair = remaining.any { it.name == ZonosEngine.BACKBONE_NAME } &&
                remaining.any { it.name == ZonosEngine.CODEC_NAME }
            val nextSpeech = remaining
                .filter { it.name !in ZONOS_NAMES }
                .maxByOrNull { it.lastModified() }
            when {
                nextSpeech != null -> persistActive(nextSpeech.name, "")
                pair -> persistActive(ACTIVE_ZONOS, "")
                else -> markerFile.delete()
            }
        }
        refresh()
    }

    private fun persistActive(active: String, sourceUrl: String) {
        packsDir.mkdirs()
        val existing = runCatching { JSONObject(markerFile.readText()) }.getOrNull()
        val url = sourceUrl.ifBlank { existing?.optString("url").orEmpty() }
        markerFile.writeText(
            JSONObject().apply {
                put("url", url)
                put("downloadedAt", System.currentTimeMillis())
                put("active", active)
            }.toString(),
        )
    }

    private fun readMarkerActive(): String? {
        if (!markerFile.exists()) return null
        val obj = runCatching { JSONObject(markerFile.readText()) }.getOrNull() ?: return null
        return obj.optString("active").takeIf { it.isNotBlank() }
    }

    fun download(
        url: String = settings.state.value.packUrl,
        sha256: String = settings.state.value.packSha256,
        expectedBytes: Long = ModelPackDefaults.expectedBytesFor(url),
    ) {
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
                ensureFreeSpace(expectedBytes)
                val previousUrl = runCatching { partUrlFile.readText() }.getOrDefault("")
                if (previousUrl != normalizedUrl) {
                    partFile.delete()
                    partUrlFile.writeText(normalizedUrl)
                }
                val existingBytes = if (partFile.exists()) partFile.length() else 0L
                if (expectedBytes <= 0 || existingBytes != expectedBytes) {
                    val downloadFileName =
                        normalizedUrl.substringAfterLast('/').substringBefore('?')
                    downloadToPartFile(normalizedUrl, expectedBytes, downloadFileName)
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
                // Keep an already-installed model usable after a canceled re-download.
                refresh()
            } catch (t: Throwable) {
                _state.value = PackState.Failed(t.message ?: "ダウンロードに失敗しました")
            }
        }
    }

    /**
     * Imports a user-picked GGUF file. The stream is copied to the part file while its
     * SHA-256 is computed in the same pass, then verified (GGUF magic always, published
     * SHA-256 when the file name matches a known quantization) and installed.
     */
    fun importGguf(uri: Uri) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                packsDir.mkdirs()
                partFile.delete()
                partUrlFile.delete()
                val resolver = context.contentResolver
                var displayName = "irodori-model.gguf"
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
                val fileName = sanitizeGgufName(displayName)
                ensureFreeSpace(totalBytes)
                val input = resolver.openInputStream(uri)
                    ?: throw IllegalStateException("ファイルを開けませんでした")
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                var lastTick = SystemClock.elapsedRealtime()
                _state.value = PackState.Importing(0, totalBytes)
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
                                _state.value = PackState.Importing(copied, totalBytes)
                            }
                        }
                    }
                }
                _state.value = PackState.Importing(copied, totalBytes)
                if (copied < 1024L) {
                    throw IllegalStateException("ファイルが小さすぎます（${formatBytes(copied)}）")
                }
                if (!hasGgufMagic(partFile)) {
                    throw IllegalStateException("GGUFファイルではありません（先頭マジックを確認できません）")
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                val known = ModelPackDefaults.knownFor(fileName)
                if (known != null && !sha.equals(known.sha256, ignoreCase = true)) {
                    throw IllegalStateException(
                        "SHA-256が一致しません（${known.fileName} と中身が異なります。破損したファイルの可能性があります）",
                    )
                }
                _state.value = PackState.Verifying(1f)
                install(partFile, fileName)
            } catch (cancel: CancellationException) {
                // Keep an already-installed model usable after a canceled import.
                refresh()
            } catch (t: Throwable) {
                partFile.delete()
                _state.value = PackState.Failed(t.message ?: "インポートに失敗しました")
            }
        }
    }

    private fun sanitizeGgufName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val safe = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (safe.isBlank() || !safe.endsWith(".gguf", ignoreCase = true)) {
            "irodori-model.gguf"
        } else {
            safe
        }
    }

    private fun hasGgufMagic(file: File): Boolean = runCatching {
        FileInputStream(file).use { input ->
            input.read() == 0x47 && input.read() == 0x47 && input.read() == 0x55 && input.read() == 0x46
        }
    }.getOrDefault(false)

    /**
     * Downloads a listed model (single file, or a backbone+companion pair) into a
     * staging directory, verifies size/SHA-256 per file, then replaces the install
     * contents atomically enough for a mid-download cancel to keep the old model.
     */
    fun downloadModel(model: ModelPackDefaults.DownloadableModel) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                packsDir.mkdirs()
                val stagingDir = File(packsDir, "staging")
                stagingDir.deleteRecursively()
                stagingDir.mkdirs()
                val files = listOf(model) + listOfNotNull(model.companion)
                for (file in files) {
                    val dest = File(stagingDir, file.fileName)
                    if (dest.isFile && dest.length() == file.sizeBytes &&
                        sha256Of(dest) == file.sha256) {
                        continue
                    }
                    ensureFreeSpace(file.sizeBytes)
                    partFile.delete()
                    partUrlFile.writeText(file.url)
                    downloadToPartFile(file.url, file.sizeBytes, file.fileName)
                    if (partFile.length() != file.sizeBytes) {
                        throw IllegalStateException(
                            "ファイルサイズが一致しません (expected=${file.sizeBytes}, actual=${partFile.length()})",
                        )
                    }
                    _state.value = PackState.Verifying(0f)
                    verifySha256(partFile, file.sha256)
                    if (!partFile.renameTo(dest)) {
                        partFile.copyTo(dest, overwrite = true)
                        partFile.delete()
                    }
                }
                contentDir.mkdirs()
                stagingDir.listFiles()?.forEach { staged ->
                    val target = File(contentDir, staged.name)
                    if (!staged.renameTo(target)) {
                        staged.copyTo(target, overwrite = true)
                    }
                }
                stagingDir.deleteRecursively()
                partUrlFile.delete()
                persistActive(
                    if (model.companion != null) ACTIVE_ZONOS else model.fileName,
                    model.url,
                )
                refresh()
            } catch (cancel: CancellationException) {
                refresh()
            } catch (t: Throwable) {
                _state.value = PackState.Failed(t.message ?: "ダウンロードに失敗しました")
            }
        }
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    /** Deletes only the active model; other retained models stay available. */
    fun delete() {
        job?.cancel()
        job = null
        val ready = _state.value as? PackState.Ready
        when {
            ready?.activeIsZonos == true -> deleteModelFiles(ZONOS_NAMES)
            ready?.modelFile != null -> deleteModelFiles(setOf(ready.modelFile!!.name))
            else -> {
                packsDir.deleteRecursively()
                refresh()
            }
        }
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

    private suspend fun downloadToPartFile(url: String, expectedBytes: Long, fileName: String) {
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
        _state.value = PackState.Downloading(downloaded, total, 0, fileName)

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
                        _state.value = PackState.Downloading(downloaded, total, speed, fileName)
                    }
                }
            }
        }
        connection.disconnect()
        _state.value = PackState.Downloading(downloaded, total, speed, fileName)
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
            contentDir.mkdirs()
            val destination = File(contentDir, fileName)
            if (!downloaded.renameTo(destination)) {
                downloaded.copyTo(destination, overwrite = true)
                downloaded.delete()
            }
        }
        downloaded.delete()
        partUrlFile.delete()
        if (fileName.endsWith(".zip", ignoreCase = true)) {
            writeMarker(sourceUrl)
        } else {
            persistActive(fileName, sourceUrl)
        }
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
        private const val ACTIVE_ZONOS = "__zonos__"
        private val ZONOS_NAMES = setOf(ZonosEngine.BACKBONE_NAME, ZonosEngine.CODEC_NAME)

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

    /** A published Irodori-TTS v5 GGUF quantization (size + SHA-256 from the model repo). */
    data class KnownGguf(val fileName: String, val sizeBytes: Long, val sha256: String)

    val KNOWN_GGUFS: List<KnownGguf> = listOf(
        KnownGguf(
            "Irodori-TTS-1.3B-v5-F16.gguf", 2_747_820_800L,
            "b24bd6f61a26f4e85e75b03581974c50c7fb933fd5397a311ffc23f3c4eada75",
        ),
        KnownGguf(
            "Irodori-TTS-1.3B-v5-Q8_0.gguf", EXPECTED_BYTES, DEFAULT_SHA256,
        ),
        KnownGguf(
            "Irodori-TTS-1.3B-v5-Q6_K.gguf", 1_394_951_520L,
            "5136a9b51c62b455e46510eac08bd2678dd7d859d690c94a816e461a95482a74",
        ),
        KnownGguf(
            "Irodori-TTS-1.3B-v5-Q5_K.gguf", 1_250_495_200L,
            "69bda22a917dad8bae66084643f444329b1d4d67e5c28e3069efaf2f0cf407aa",
        ),
        KnownGguf(
            "Irodori-TTS-1.3B-v5-Q4_K.gguf", 1_114_537_056L,
            "aa211fe4f6da4f21fedf19099e4b468c06401aedf633d9c382dc88933c45e0f3",
        ),
    )

    fun knownFor(fileName: String): KnownGguf? =
        if (fileName.trim().equals(PDD_FILE, ignoreCase = true)) KnownGguf(PDD_FILE, 1_759_757_216L, PDD_HASH)
        else KNOWN_GGUFS.firstOrNull { it.fileName.equals(fileName.trim(), ignoreCase = true) }

    /** A directly downloadable GGUF offered on the supported-models screen. */
    data class DownloadableModel(
        val fileName: String,
        val family: String,
        val url: String,
        val sha256: String,
        val sizeBytes: Long,
        val specialty: String = "",
        /** Optional second file (e.g. ZONOS3-Mini's codec) downloaded with this model. */
        val companion: DownloadableModel? = null,
    )

    private const val HF_V5 = "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF/resolve/main/"
    private const val HF_QWEN06 =
        "https://huggingface.co/sakasegawa/Qwen3-TTS-12Hz-0.6B-CustomVoice-GGUF/resolve/main/"

    /**
     * Smartphone-sized picks that speech.cpp supports and that were verified to
     * synthesize with this app's engine options. One fixed quantization per model
     * (no user selection): sizes/SHA-256 are the published file metadata and
     * downloads are verified against them before install.
     */
    private const val PDD_FILE = "Irodori-TTS-1.3B-PDD-4step-v5-Q8_0.gguf"
    private const val PDD_HASH = "33b87bec3b9bcc7d777b7ecdaebd2b987584883098e119949f9aaf40cb3ad25d"

    val DOWNLOADABLE_MODELS: List<DownloadableModel> = listOf(
        DownloadableModel(
            "Irodori-TTS-1.3B-v5-Q8_0.gguf", "Irodori-TTS v5-Small",
            HF_V5 + "Irodori-TTS-1.3B-v5-Q8_0.gguf",
            "b7e32a22df96c0de6c720b8f1fefcb44e4f4f2660e8e55d1ca310e703ac6cda7",
            1_658_369_632L, "日本語の感情表現が得意です。\nタグで話し方を指定できます。",
        ),
        DownloadableModel(
            "Qwen3-TTS-12Hz-0.6B-CustomVoice-Q8_0.gguf", "Qwen3-TTS 0.6B CustomVoice",
            HF_QWEN06 + "Qwen3-TTS-12Hz-0.6B-CustomVoice-Q8_0.gguf",
            "f606ea3981aa42762b16db9a94826d2d560eb60f0b102001618f40d5a2f78cc6",
            1_213_534_464L, "10言語に対応し、9種の声を使えます。",
        ),
        DownloadableModel(
            ZonosEngine.BACKBONE_NAME, "ZONOS3-Mini",
            "https://huggingface.co/Zyphra/ZONOS3-Mini/resolve/main/gguf/backbone-ptq.gguf",
            "66fceb6d73a8c30bde80249e4112bb308380ab7f3384fa11c8e4048115e4ceec",
            663_150_624L, "多言語合成が高速です。声の特徴を再現できます。",
            companion = DownloadableModel(
                ZonosEngine.CODEC_NAME, "ZONOS3-Mini",
                "https://huggingface.co/Zyphra/ZONOS3-Mini/resolve/main/gguf/zac-keep2.gguf",
                "834e5b70b88294afc3c702a478487e0664dcc6b574c16fc6167d72444aabeafd",
                452_325_440L,
            ),
        ),
    ) + if (dev.irodori.tts.engine.SuperDecoder.supported) listOf(
        DownloadableModel(
            PDD_FILE, "Irodori v5 PDD 4step · w768対応",
            "https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-PDD-4step-GGUF/resolve/main/$PDD_FILE",
            PDD_HASH, 1_759_757_216L, "Super Performance 専用。設定でデコーダーを選択できます。",
        ),
    ) else emptyList()
}
