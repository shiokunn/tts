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
    /** Use speech.cpp when its GGUF is ready, otherwise an older pack/stub or device TTS. */
    AUTO,

    /** Always use the speech.cpp Irodori engine; report a clear error if the GGUF is absent. */
    SPEECH_CPP,

    /** Always use ZONOS3-Mini (CrispASR); report a clear error if its files are absent. */
    ZONOS,

    /** Always use the stub Irodori engine (useful while designing the UI). */
    STUB,

    /** Always use the device TTS. */
    SYSTEM,
}

/**
 * Sampling parameters shared by the stub and speech.cpp. The native engine maps them to
 * speech.cpp's steps/CFG/duration/seed request options.
 */
data class AppSettings(
    /**
     * Diffusion steps. 0 = use the model file's own default (4 for MeanFlow
     * Irodori v5, 40 for RF models); the engine must not force a value then.
     * Fresh installs and parameter reset use the model default; installs
     * carrying the old default 12 are migrated once (see initialSteps).
     */
    val steps: Int = 0,
    val cfgText: Float = 3.0f,
    val cfgVoice: Float = 3.0f,
    val cfgStyle: Float = 5.0f,
    val cfgTag: Float = 5.0f,
    val durationScale: Float = 1.0f,
    val seed: Int = 0,
    val randomSeed: Boolean = true,
    val engineMode: EngineMode = EngineMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val packUrl: String = ModelPackDefaults.DEFAULT_URL,
    val packSha256: String = ModelPackDefaults.DEFAULT_SHA256,
    /** Whether the POST_NOTIFICATIONS prompt has been shown at a generation tap. */
    val notificationsAsked: Boolean = false,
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

    /**
     * One-time migration of the pre-auto default: installs that never touched
     * the steps setting carry the old default 12. Those move to 0 (model
     * default) exactly once; anyone who explicitly re-sets 12 afterwards
     * keeps it (the marker is written either way). Reversible in the UI.
     */
    private fun initialSteps(): Int {
        val stored = prefs.getInt(KEY_STEPS, 0)
        if (!prefs.contains(KEY_STEPS_MIGRATED) && stored == 12) {
            prefs.edit().putInt(KEY_STEPS, 0).putBoolean(KEY_STEPS_MIGRATED, true).apply()
            return 0
        }
        if (!prefs.contains(KEY_STEPS_MIGRATED)) {
            prefs.edit().putBoolean(KEY_STEPS_MIGRATED, true).apply()
        }
        return stored
    }

    private fun load(): AppSettings = AppSettings(
        steps = initialSteps(),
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
        packSha256 = prefs.getString(KEY_PACK_SHA, ModelPackDefaults.DEFAULT_SHA256).orEmpty(),
        notificationsAsked = prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false),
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
            .putBoolean(KEY_NOTIFICATIONS_ASKED, value.notificationsAsked)
            .apply()
    }

    private companion object {
        const val KEY_STEPS = "steps"
        const val KEY_STEPS_MIGRATED = "steps_auto_migrated"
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
        const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"
    }
}
