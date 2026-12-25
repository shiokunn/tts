package dev.irodori.tts.engine

import android.os.Build
import dev.irodori.tts.core.HardwareInfo
import java.io.File

/** Reads SoC/CPU capability information on-device without requiring root. */
object AndroidHardware {
    fun read(): HardwareInfo {
        val cpuInfo = runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")
        val features = Regex("(?m)^Features\\s*:\\s*(.+)$")
            .find(cpuInfo)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotBlank() }
            ?.map { it.lowercase() }
            ?.toSet()
            .orEmpty()
        val parts = Regex("(?m)^CPU part\\s*:\\s*(0x[0-9a-fA-F]+)")
            .findAll(cpuInfo)
            .mapNotNull { it.groupValues[1].removePrefix("0x").toIntOrNull(16) }
            .toSet()
        val soc = if (Build.VERSION.SDK_INT >= 31) {
            runCatching { Build.SOC_MODEL }.getOrDefault("")
        } else {
            ""
        }.ifBlank {
            runCatching { File("/sys/devices/soc0/machine").readText().trim() }.getOrDefault("")
        }
        val manufacturer = if (Build.VERSION.SDK_INT >= 31) {
            runCatching { Build.SOC_MANUFACTURER }.getOrDefault("")
        } else {
            ""
        }
        return HardwareInfo(
            socModel = soc,
            socManufacturer = manufacturer,
            hardware = Build.HARDWARE.orEmpty(),
            cpuFeatures = features,
            cpuParts = parts,
        )
    }
}
