package dev.irodori.tts.core

import android.content.Context
import android.os.Build
import dev.irodori.tts.engine.AndroidHardware
import dev.irodori.tts.engine.EngineProvider
import dev.irodori.tts.engine.ThemeTextEngine
import java.io.File

/** Process-wide singletons; created once from [dev.irodori.tts.IrodoriApp]. */
class AppContainer(context: Context) {

    val messages = UiMessageBus()
    val settings = SettingsRepository(context)
    val packs = ModelPackManager(context, settings)
    val llmModels = LlmModelManager(context)
    val themeText = ThemeTextEngine(llmModels)
    val history = HistoryRepository(context)
    val draft = DraftStore(context)
    val diagnostics = DiagnosticsLogStore(context)
    val player = AudioPlayer(context.applicationContext, messages, diagnostics)
    val engines = EngineProvider(context, settings, packs)

    private val observationHardware = runCatching { AndroidHardware.read() }
        .getOrNull() ?: HardwareInfo()
    private val observationDeviceClass = buildString {
        append(observationHardware.socModel.ifBlank { "?" }).append('/')
        append(observationHardware.hardware.ifBlank { "?" }).append('/')
        append(Build.SUPPORTED_ABIS.firstOrNull() ?: "?")
    }.replace('|', '_')

    private fun observationModelKey(pack: PackState): String = when (pack) {
        is PackState.Ready -> if (pack.activeIsZonos) {
            val sizes = runCatching {
                pack.root.listFiles()
                    ?.filter { it.isFile && it.extension.equals("gguf", ignoreCase = true) }
                    ?.map { it.length() }
                    ?.sorted()
                    ?.joinToString("+")
                    .orEmpty()
            }.getOrDefault("")
            "zonos3-mini:$sizes"
        } else {
            "irodori-gguf:${pack.modelFile?.length() ?: 0L}"
        }
        else -> "none"
    }

    /** Phase 5 observation mode: separate versioned log; existing settings/history untouched. */
    val observation = ObservationRecorder(
        store = ObservationStore(File(context.filesDir, "observation/performance.log")),
        environment = {
            val current = settings.state.value
            ObservationEnvironment(
                deviceClass = observationDeviceClass,
                modelKey = observationModelKey(packs.state.value),
                engineId = engines.resolveNow().id,
                engineMode = current.engineMode.name,
                engineVariant = current.engineVariant.name,
                codecVariant = current.codecVariant.name,
                codecUpQ8 = current.codecUpQ8,
            )
        },
    )

    /** Process-wide generation owner; survives any screen/ViewModel lifetime. */
    val generation = GenerationController(context, engines, history, diagnostics, observation)
}
