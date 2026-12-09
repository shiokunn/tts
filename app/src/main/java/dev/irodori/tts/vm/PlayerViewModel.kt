package dev.irodori.tts.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.core.FileTools
import dev.irodori.tts.core.PlaybackState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the mini player / Now Playing screen. Playback itself lives in the process-wide
 * [dev.irodori.tts.core.AudioPlayer] so the generation tab and history tab share one queue.
 */
class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as IrodoriApp).container
    private val player = container.player
    private val history = container.history
    private val messages = container.messages

    val playback: StateFlow<PlaybackState> = player.state

    fun toggle() {
        val item = player.state.value.item ?: return
        player.toggle(item)
    }

    fun next() = player.next()

    fun previous() = player.previous()

    fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    fun dismiss() = player.stop()

    fun saveCurrent() {
        val item = player.state.value.item ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val name = "irodori_${System.currentTimeMillis()}.wav"
            val location = withContext(Dispatchers.IO) {
                FileTools.exportToMusic(app, item.file, name)
            }
            messages.show(if (location != null) "保存しました: $location" else "WAVの保存に失敗しました")
        }
    }

    fun deleteCurrent() {
        val item = player.state.value.item ?: return
        val entry = history.entries.value.firstOrNull { it.id == item.tag }
        player.onHistoryRemoved(item.tag)
        if (entry == null) {
            // Reference-audio previews are not history entries; just close the player.
            player.stop()
            messages.show("プレビューを閉じました")
            return
        }
        viewModelScope.launch {
            history.delete(entry.id)
            messages.show("履歴を1件削除しました")
        }
    }
}
