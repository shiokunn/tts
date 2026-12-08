package dev.irodori.tts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.irodori.tts.ui.AppRoot
import dev.irodori.tts.ui.theme.IrodoriTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IrodoriTheme {
                AppRoot()
            }
        }
    }
}
