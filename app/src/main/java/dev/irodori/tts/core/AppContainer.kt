package dev.irodori.tts.core

import android.content.Context
import dev.irodori.tts.engine.EngineProvider

/** Process-wide singletons; created once from [dev.irodori.tts.IrodoriApp]. */
class AppContainer(context: Context) {

    val messages = UiMessageBus()
    val settings = SettingsRepository(context)
    val packs = ModelPackManager(context, settings)
    val history = HistoryRepository(context)
    val player = AudioPlayer(context.applicationContext, messages)
    val engines = EngineProvider(context, settings, packs)

    /** Process-wide generation owner; survives any screen/ViewModel lifetime. */
    val generation = GenerationController(context, engines, history)
}
