package dev.irodori.tts.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import dev.irodori.tts.BuildConfig
import dev.irodori.tts.engine.AndroidHardware
import java.io.File

/** App-private append-only generation diagnostics; exported as plain text on demand. */
class DiagnosticsLogStore(context: Context) {

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "diagnostics")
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
        append("abis=").append(Build.SUPPORTED_ABIS.joinToString(",")).append('\n')
        append("cpu_cores=").append(Runtime.getRuntime().availableProcessors()).append('\n')
        val hardware = runCatching { AndroidHardware.read() }.getOrNull()
        if (hardware != null) {
            if (hardware.cpuFeatures.isNotEmpty()) {
                append("cpu_features=")
                    .append(hardware.cpuFeatures.sorted().joinToString(","))
                    .append('\n')
            }
            if (hardware.cpuParts.isNotEmpty()) {
                append("cpu_parts=")
                    .append(
                        hardware.cpuParts.sorted()
                            .joinToString(",") { "0x" + it.toString(16) },
                    )
                    .append('\n')
            }
        }
        val memory = runCatching {
            val manager = appContext.getSystemService(ActivityManager::class.java)
            if (manager == null) {
                null
            } else {
                ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
            }
        }.getOrNull()
        if (memory != null) {
            append("ram_total_mb=").append(memory.totalMem / (1024L * 1024L)).append('\n')
            append("ram_available_mb=").append(memory.availMem / (1024L * 1024L)).append('\n')
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val thermal = runCatching {
                appContext.getSystemService(PowerManager::class.java)?.currentThermalStatus
            }.getOrNull()
            if (thermal != null) {
                append("thermal_status=").append(thermalName(thermal))
                    .append(" (").append(thermal).append(")\n")
            }
        }
        append("--- events (generation / playback) ---\n")
    }

    private fun thermalName(status: Int): String = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> "none"
        PowerManager.THERMAL_STATUS_LIGHT -> "light"
        PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
        PowerManager.THERMAL_STATUS_SEVERE -> "severe"
        PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
        else -> "unknown"
    }

    companion object {
        private const val MAX_BYTES = 512L * 1024L
    }
}
