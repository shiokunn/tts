package dev.irodori.tts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import dev.irodori.tts.ui.AppRoot
import dev.irodori.tts.ui.theme.IrodoriTheme
import dev.irodori.tts.ui.theme.LocalIsDarkTheme
import dev.irodori.tts.ui.theme.SystemBarsEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val container = (application as IrodoriApp).container
            val settings by container.settings.state.collectAsStateWithLifecycle()
            IrodoriTheme(themeMode = settings.themeMode) {
                SystemBarsEffect(darkTheme = LocalIsDarkTheme.current)
                AppRoot()
            }
        }
    }
}
