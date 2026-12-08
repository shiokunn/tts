package dev.irodori.tts

import android.app.Application
import dev.irodori.tts.core.AppContainer

class IrodoriApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
