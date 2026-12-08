package dev.irodori.tts.core

import android.media.MediaPlayer
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlaybackState(
    val tag: String? = null,
    val playing: Boolean = false,
    val durationMs: Int = 0,
)

/**
 * A single app-wide player. [tag] identifies which list row / button owns the sound so the
 * UI can draw the right play/stop icon.
 */
class AudioPlayer(private val messages: UiMessageBus) {

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null

    fun toggle(file: File, tag: String) {
        if (_state.value.playing && _state.value.tag == tag) stop() else play(file, tag)
    }

    fun play(file: File, tag: String) {
        stop()
        if (!file.exists()) {
            messages.show("音声ファイルが見つかりません: ${file.name}")
            return
        }
        val player = MediaPlayer()
        mediaPlayer = player
        try {
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { prepared ->
                prepared.start()
                _state.value = PlaybackState(tag = tag, playing = true, durationMs = prepared.duration)
            }
            player.setOnCompletionListener { stop() }
            player.setOnErrorListener { _, _, _ ->
                stop()
                messages.show("音声を再生できませんでした")
                true
            }
            player.prepareAsync()
        } catch (t: Throwable) {
            runCatching { player.release() }
            mediaPlayer = null
            messages.show("再生エラー: ${t.message ?: "不明なエラー"}")
        }
    }

    fun stop() {
        mediaPlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        mediaPlayer = null
        _state.value = PlaybackState()
    }

    fun release() = stop()
}
