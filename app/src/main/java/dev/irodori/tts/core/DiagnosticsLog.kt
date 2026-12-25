package dev.irodori.tts.core

import android.content.Context
import android.os.Build
import dev.irodori.tts.BuildConfig
import java.io.File

/** App-private append-only generation diagnostics; exported as plain text on demand. */
class DiagnosticsLogStore(context: Context) {

    private val dir = File(context.filesDir, "diagnostics")
    private val file = File(dir, "generation.log")
    private val lock = Any()

    fun append(event: DiagnosticsEvent) {
        val text = DiagnosticsFormatter.format(event)
        synchronized(lock) {
            runCatching {
                dir.mkdirs()
                if (file.length() > MAX_BYTES) {
                    // Keep the tail half instead of unbounded growth.
                    val lines = file.readLines()
                    file.writeText(lines.drop(lines.size / 2).joinToString("\n", postfix = "\n"))
                }
                file.appendText(text + "\n")
            }
        }
    }

    fun readAll(): String = synchronized(lock) {
        runCatching { if (file.exists()) file.readText() else "" }.getOrDefault("")
    }

    fun clear() {
        synchronized(lock) {
            runCatching { if (file.exists()) file.delete() }
        }
    }

    fun exportText(): String = header() + readAll()

    private fun header(): String = buildString {
        append("Irodori TTS diagnostics log\n")
        append("app_version=").append(BuildConfig.VERSION_NAME)
            .append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("build=").append(BuildConfig.FLAVOR).append('/').append(BuildConfig.BUILD_TYPE).append('\n')
        append("android=").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        val soc = runCatching {
            if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else ""
        }.getOrDefault("")
        append("soc=").append(soc).append(" / hardware=").append(Build.HARDWARE).append('\n')
        append("--- generation events ---\n")
    }

    companion object {
        private const val MAX_BYTES = 512L * 1024L
    }
}
