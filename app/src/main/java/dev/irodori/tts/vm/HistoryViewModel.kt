package dev.irodori.tts.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.core.FileTools
import dev.irodori.tts.core.HistoryEntry
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.core.toPlaybackItem
import dev.irodori.tts.core.toPlaybackQueue
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HistoryViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as IrodoriApp).container
    private val history = container.history
    private val player = container.player
    private val messages = container.messages

    val entries: StateFlow<List<HistoryEntry>> = history.entries
    val playback: StateFlow<PlaybackState> = player.state

    fun togglePlayback(entry: HistoryEntry) {
        player.toggle(entry.toPlaybackItem(), entries.value.toPlaybackQueue())
    }

    fun delete(entry: HistoryEntry) {
        if (player.state.value.tag == entry.id) player.stop()
        viewModelScope.launch {
            history.delete(entry.id)
            messages.show("履歴を1件削除しました")
        }
    }

    fun clearAll() {
        player.stop()
        viewModelScope.launch {
            history.clear()
            messages.show("履歴をすべて削除しました")
        }
    }

    fun save(entry: HistoryEntry) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val source = File(entry.audioPath)
            val name = "irodori_${entry.createdAt}.wav"
            val location = withContext(Dispatchers.IO) { FileTools.exportToMusic(app, source, name) }
            messages.show(if (location != null) "保存しました: $location" else "WAVの保存に失敗しました")
        }
    }

    fun stopPlayback() = player.stop()
}
