package dev.irodori.tts.engine

import android.content.Context
import android.os.Build
import dev.irodori.tts.BuildConfig

internal object SuperDecoder {
    val supported: Boolean get() = BuildConfig.FLAVOR == "superPerformance" &&
        Build.VERSION.SDK_INT >= 36 && Build.MANUFACTURER == "FCNT" && Build.MODEL == "M08" &&
        Build.SOC_MODEL == "MT6897" && Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a")

    val modes = linkedMapOf(1 to "標準 F32", 5 to "標準 + Q8", 3 to "w768 F32", 7 to "w768 + Q8")
    private fun prefs(context: Context) = context.getSharedPreferences("super_decoder", Context.MODE_PRIVATE)
    fun mode(context: Context): Int = if (!supported) 0 else
        prefs(context).getInt("mode", 1).takeIf { it in modes } ?: 1

    fun select(context: Context, mode: Int) {
        require(supported && mode in modes)
        prefs(context).edit().putInt("mode", mode).apply()
    }
}
