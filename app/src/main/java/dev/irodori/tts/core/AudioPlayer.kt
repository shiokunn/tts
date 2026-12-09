package dev.irodori.tts.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max

/** One playable row shown by the mini player / Now Playing screen. */
data class PlaybackItem(
    val tag: String,
    val file: File,
    val title: String,
    val subtitle: String,
)

data class PlaybackState(
    val item: PlaybackItem? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queueSize: Int = 0,
    val queueIndex: Int = 0,
) {
    val tag: String? get() = item?.tag
    val canSkip: Boolean get() = queueSize > 1
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * A single app-wide player.
 *
 * Completion intentionally stops at the final position instead of advancing to the next
 * item, so generated speech cannot start a different history item without a user action.
 */
class AudioPlayer(
    context: Context,
    private val messages: UiMessageBus,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var queue: List<PlaybackItem> = emptyList()
    private var index: Int = -1
    private var ticker: Job? = null
    private var prepared = false
    private var pendingSeekMs: Long? = null
    private var pausedForFocusLoss = false
    private var startSuppressed = false
    private var volumeBeforeDuck = 1f

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change -> onFocusChange(change) }
            .build()
    }

    /** Play or pause [item]; starting a different item replaces the queue. */
    fun toggle(item: PlaybackItem, queue: List<PlaybackItem> = listOf(item)) {
        val current = _state.value
        if (current.item?.tag == item.tag) {
            if (current.playing) pause() else resume()
        } else {
            play(item, queue)
        }
    }

    fun play(item: PlaybackItem, newQueue: List<PlaybackItem> = listOf(item)) {
        if (!item.file.exists()) {
            messages.show("音声ファイルが見つかりません: ${item.file.name}")
            return
        }
        if (!requestAudioFocus()) {
            messages.show("他のアプリが音声を再生中のため開始できません")
            return
        }
        releaseMediaPlayer()

        queue = if (newQueue.any { it.tag == item.tag }) newQueue else listOf(item)
        index = queue.indexOfFirst { it.tag == item.tag }.coerceAtLeast(0)
        prepared = false
        pendingSeekMs = null
        pausedForFocusLoss = false
        startSuppressed = false
        _state.value = PlaybackState(
            item = item,
            playing = false,
            positionMs = 0L,
            durationMs = 0L,
            queueSize = queue.size,
            queueIndex = index,
        )

        val player = MediaPlayer()
        mediaPlayer = player
        try {
            player.setDataSource(item.file.absolutePath)
            player.setOnPreparedListener { preparedPlayer ->
                if (mediaPlayer !== preparedPlayer) return@setOnPreparedListener
                prepared = true
                pendingSeekMs?.let { seek ->
                    runCatching { preparedPlayer.seekTo(seek.toInt()) }
                    pendingSeekMs = null
                }
                val duration = preparedPlayer.duration.coerceAtLeast(0).toLong()
                if (startSuppressed) {
                    startSuppressed = false
                    _state.update {
                        it.copy(
                            playing = false,
                            positionMs = 0L,
                            durationMs = duration,
                        )
                    }
                } else {
                    runCatching { preparedPlayer.start() }
                    _state.update {
                        it.copy(
                            playing = true,
                            durationMs = duration,
                        )
                    }
                    startTicker()
                }
            }
            player.setOnCompletionListener {
                if (mediaPlayer !== player) return@setOnCompletionListener
                // Keep the current item visible, but stop. Do not auto-advance.
                stopTicker()
                abandonAudioFocus()
                _state.update {
                    it.copy(
                        playing = false,
                        positionMs = it.durationMs,
                    )
                }
            }
            player.setOnErrorListener { _, what, extra ->
                if (mediaPlayer === player) {
                    stopTicker()
                    releaseMediaPlayer()
                    abandonAudioFocus()
                    // Keep the item in the mini player so the user can retry, but never
                    // report this as completed playback.
                    _state.update { it.copy(playing = false) }
                    messages.show("音声を再生できませんでした ($what/$extra)")
                }
                true
            }
            player.prepareAsync()
        } catch (t: Throwable) {
            runCatching { player.release() }
            if (mediaPlayer === player) mediaPlayer = null
            prepared = false
            stopTicker()
            abandonAudioFocus()
            _state.update { it.copy(playing = false) }
            messages.show("再生エラー: ${t.message ?: "不明なエラー"}")
        }
    }

    fun pause() = pauseInternal(abandonFocus = true)

    private fun pauseInternal(abandonFocus: Boolean) {
        if (!_state.value.playing) {
            if (abandonFocus) abandonAudioFocus()
            return
        }
        runCatching { mediaPlayer?.pause() }
        stopTicker()
        _state.update {
            it.copy(
                playing = false,
                positionMs = currentPositionMs(),
            )
        }
        if (abandonFocus) {
            pausedForFocusLoss = false
            abandonAudioFocus()
        }
    }

    fun resume() {
        if (_state.value.item == null) return
        if (!requestAudioFocus()) {
            messages.show("他のアプリが音声を再生中のため再開できません")
            return
        }
        startSuppressed = false
        val player = mediaPlayer
        if (player == null) {
            // The previous attempt failed or was released; reopen from the start.
            val item = _state.value.item ?: return
            play(item, queue)
            return
        }
        if (!prepared) {
            // Still preparing: playback starts automatically in onPrepared.
            _state.update { it.copy(playing = true) }
            return
        }
        val duration = _state.value.durationMs
        val position = _state.value.positionMs
        if (duration > 0 && position >= duration - 100L) {
            runCatching { player.seekTo(0) }
            _state.update { it.copy(positionMs = 0L) }
        }
        runCatching { player.start() }
        _state.update { it.copy(playing = true) }
        pausedForFocusLoss = false
        startTicker()
    }

    fun seekTo(positionMs: Long) {
        val duration = _state.value.durationMs
        val target = if (duration > 0) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        if (!prepared) {
            pendingSeekMs = target
        } else {
            runCatching { mediaPlayer?.seekTo(target.toInt()) }
        }
        _state.update { it.copy(positionMs = target) }
    }

    fun next() = skip(1)

    fun previous() = skip(-1)

    private fun skip(delta: Int) {
        if (queue.size <= 1) return
        // Existing behavior wraps at the ends; keep it for manual previous/next only.
        val target = Math.floorMod(index + delta, queue.size)
        play(queue[target], queue)
    }

    /**
     * Called after a history row is deleted. A deleted non-current row is removed from the
     * queue without disturbing playback; deleting the current row stops playback.
     */
    fun onHistoryRemoved(tag: String) {
        val currentTag = _state.value.tag
        if (currentTag == tag) {
            stop()
            return
        }
        if (queue.none { it.tag == tag }) return
        queue = queue.filterNot { it.tag == tag }
        val currentIndex = queue.indexOfFirst { it.tag == currentTag }
        if (currentIndex < 0) {
            stop()
            return
        }
        index = currentIndex
        _state.update { it.copy(queueSize = queue.size, queueIndex = index) }
    }

    /** Clear the mini player entirely. */
    fun stop() {
        releaseMediaPlayer()
        stopTicker()
        prepared = false
        pendingSeekMs = null
        pausedForFocusLoss = false
        startSuppressed = false
        queue = emptyList()
        index = -1
        abandonAudioFocus()
        _state.value = PlaybackState()
    }

    fun release() = stop()

    private fun releaseMediaPlayer() {
        stopTicker()
        val player = mediaPlayer
        mediaPlayer = null
        prepared = false
        if (player != null) {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
    }

    private fun currentPositionMs(): Long {
        val player = mediaPlayer ?: return _state.value.positionMs
        return runCatching { player.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                if (!_state.value.playing) break
                val duration = _state.value.durationMs
                if (duration <= 0) {
                    delay(300)
                    continue
                }
                val position = currentPositionMs().coerceIn(0L, max(duration, 0L))
                _state.update { it.copy(positionMs = position) }
                // The visible clocks are second-based; 500 ms keeps the seek bar responsive
                // without recomposing the player surfaces every frame.
                delay(500)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun requestAudioFocus(): Boolean {
        val manager = audioManager ?: return true
        return manager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        audioManager?.abandonAudioFocusRequest(focusRequest)
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedForFocusLoss = false
                // If we are still preparing, do not start when onPrepared arrives.
                startSuppressed = true
                pauseInternal(abandonFocus = true)
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.item != null) {
                    pausedForFocusLoss = true
                    if (!_state.value.playing) startSuppressed = true
                    pauseInternal(abandonFocus = false)
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val player = mediaPlayer ?: return
                runCatching {
                    volumeBeforeDuck = 1f
                    player.setVolume(0.3f, 0.3f)
                }
            }

            AudioManager.AUDIOFOCUS_GAIN -> {
                mediaPlayer?.let { player ->
                    runCatching { player.setVolume(volumeBeforeDuck, volumeBeforeDuck) }
                }
                if (pausedForFocusLoss) {
                    pausedForFocusLoss = false
                    resume()
                }
            }
        }
    }
}

fun HistoryEntry.toPlaybackItem(): PlaybackItem = PlaybackItem(
    tag = id,
    file = File(audioPath),
    title = text,
    subtitle = engineLabel,
)

fun List<HistoryEntry>.toPlaybackQueue(): List<PlaybackItem> = map { it.toPlaybackItem() }
