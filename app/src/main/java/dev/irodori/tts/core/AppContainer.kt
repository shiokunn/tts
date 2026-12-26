package dev.irodori.tts.core

import android.content.Context
import dev.irodori.tts.engine.EngineProvider
import dev.irodori.tts.engine.ThemeTextEngine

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

    /** Process-wide generation owner; survives any screen/ViewModel lifetime. */
    val generation = GenerationController(context, engines, history, diagnostics)
}
