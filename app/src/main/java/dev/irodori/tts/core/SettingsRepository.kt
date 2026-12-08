package dev.irodori.tts.core

import android.content.Context
import dev.irodori.tts.engine.GenerationParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode {
    /** Follow the Android system light/dark setting. */
    SYSTEM,

    LIGHT,

    DARK,

    /** Dark with pure black surfaces (OLED friendly). */
    AMOLED,
}

enum class EngineMode {
    /** Use the converted model pack when it is ready, otherwise the device TTS. */
    AUTO,

    /** Always use the stub Irodori engine (useful while designing the UI). */
    STUB,

    /** Always use the device TTS. */
    SYSTEM,
}

/**
 * Parameters the future ONNX engine will accept. The stub ignores most of them, but the
 * settings screen already edits them so the wire format does not change later.
 */
data class AppSettings(
    val steps: Int = 12,
    val cfgText: Float = 3.0f,
    val cfgVoice: Float = 3.0f,
    val cfgStyle: Float = 5.0f,
    val cfgTag: Float = 5.0f,
    val durationScale: Float = 1.0f,
    val seed: Int = 0,
    val randomSeed: Boolean = true,
    val engineMode: EngineMode = EngineMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val packUrl: String = "",
    val packSha256: String = "",
) {
    fun toGenerationParams(): GenerationParams = GenerationParams(
        steps = steps,
        cfgText = cfgText,
        cfgVoice = cfgVoice,
        cfgStyle = cfgStyle,
        cfgTag = cfgTag,
        durationScale = durationScale,
        seed = seed,
    )
}

class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("irodori_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        steps = prefs.getInt(KEY_STEPS, 12),
        cfgText = prefs.getFloat(KEY_CFG_TEXT, 3.0f),
        cfgVoice = prefs.getFloat(KEY_CFG_VOICE, 3.0f),
        cfgStyle = prefs.getFloat(KEY_CFG_STYLE, 5.0f),
        cfgTag = prefs.getFloat(KEY_CFG_TAG, 5.0f),
        durationScale = prefs.getFloat(KEY_DURATION_SCALE, 1.0f),
        seed = prefs.getInt(KEY_SEED, 0),
        randomSeed = prefs.getBoolean(KEY_RANDOM_SEED, true),
        engineMode = runCatching {
            EngineMode.valueOf(prefs.getString(KEY_ENGINE_MODE, EngineMode.AUTO.name)!!)
        }.getOrDefault(EngineMode.AUTO),
        themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)!!)
        }.getOrDefault(ThemeMode.SYSTEM),
        packUrl = prefs.getString(KEY_PACK_URL, ModelPackDefaults.DEFAULT_URL).orEmpty(),
        packSha256 = prefs.getString(KEY_PACK_SHA, "").orEmpty(),
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        if (next == _state.value) return
        _state.value = next
        persist(next)
    }

    private fun persist(value: AppSettings) {
        prefs.edit()
            .putInt(KEY_STEPS, value.steps)
            .putFloat(KEY_CFG_TEXT, value.cfgText)
            .putFloat(KEY_CFG_VOICE, value.cfgVoice)
            .putFloat(KEY_CFG_STYLE, value.cfgStyle)
            .putFloat(KEY_CFG_TAG, value.cfgTag)
            .putFloat(KEY_DURATION_SCALE, value.durationScale)
            .putInt(KEY_SEED, value.seed)
            .putBoolean(KEY_RANDOM_SEED, value.randomSeed)
            .putString(KEY_ENGINE_MODE, value.engineMode.name)
            .putString(KEY_THEME_MODE, value.themeMode.name)
            .putString(KEY_PACK_URL, value.packUrl)
            .putString(KEY_PACK_SHA, value.packSha256)
            .apply()
    }

    private companion object {
        const val KEY_STEPS = "steps"
        const val KEY_CFG_TEXT = "cfg_text"
        const val KEY_CFG_VOICE = "cfg_voice"
        const val KEY_CFG_STYLE = "cfg_style"
        const val KEY_CFG_TAG = "cfg_tag"
        const val KEY_DURATION_SCALE = "duration_scale"
        const val KEY_SEED = "seed"
        const val KEY_RANDOM_SEED = "random_seed"
        const val KEY_ENGINE_MODE = "engine_mode"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_PACK_URL = "pack_url"
        const val KEY_PACK_SHA = "pack_sha256"
    }
}
