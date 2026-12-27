package dev.irodori.tts.vm

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.core.AppSettings
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.ThemeMode
import dev.irodori.tts.engine.EngineStatus
import kotlinx.coroutines.flow.StateFlow

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as IrodoriApp).container
    private val settings = container.settings
    private val packs = container.packs

    val state: StateFlow<AppSettings> = settings.state
    val packState: StateFlow<PackState> = packs.state
    val engineStatus: StateFlow<EngineStatus> = container.engines.status

    /** Capabilities of the loaded speech.cpp model file; null until loaded. */
    val speechCapabilities = container.engines.speechCapabilities

    fun setEngineMode(mode: EngineMode) = update { it.copy(engineMode = mode) }

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    /** 0 = model default (see [AppSettings.steps]); 4..40 = explicit override. */
    fun setSteps(value: Int) = update { it.copy(steps = value.coerceIn(0, 40)) }

    fun setCfgText(value: Float) = update { it.copy(cfgText = value.coerceIn(0f, 8f)) }

    fun setCfgVoice(value: Float) = update { it.copy(cfgVoice = value.coerceIn(0f, 8f)) }

    fun setCfgStyle(value: Float) = update { it.copy(cfgStyle = value.coerceIn(0f, 8f)) }

    fun setCfgTag(value: Float) = update { it.copy(cfgTag = value.coerceIn(0f, 8f)) }

    fun setDurationScale(value: Float) = update { it.copy(durationScale = value.coerceIn(0.5f, 2f)) }

    fun setRandomSeed(enabled: Boolean) = update { it.copy(randomSeed = enabled) }

    fun setSeed(value: Int) = update { it.copy(seed = value) }

    fun setPackUrl(url: String) = update { it.copy(packUrl = url) }

    fun setPackSha256(sha: String) = update { it.copy(packSha256 = sha) }

    fun resetParameters() = update {
        it.copy(
            steps = 0,
            cfgText = 3.0f,
            cfgVoice = 3.0f,
            cfgStyle = 5.0f,
            cfgTag = 5.0f,
            durationScale = 1.0f,
            randomSeed = true,
        )
    }

    fun downloadPack() = packs.download()

    fun installPdd() {
        val defaults = dev.irodori.tts.core.ModelPackDefaults
        val model = defaults.DOWNLOADABLE_MODELS.firstOrNull { it.fileName == defaults.PDD_FILE } ?: return
        val ready = packState.value as? PackState.Ready
        if (ready != null && java.io.File(ready.root, model.fileName).isFile) packs.activateDownloadable(model)
        else packs.downloadModel(model)
    }

    fun importModel(uri: Uri) = packs.importGguf(uri)

    fun cancelPack() = packs.cancel()

    fun deletePack() = packs.delete()

    fun refreshPack() = packs.refresh()

    fun dismissPackError() = packs.dismissError()

    /** Shareable plain-text diagnostics (no prose, captions or reference audio). */
    fun diagnosticsLogText(): String = container.diagnostics.exportText()

    private fun update(transform: (AppSettings) -> AppSettings) = settings.update(transform)
}
