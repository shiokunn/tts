package dev.irodori.tts.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.SystemClock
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

/**
 * A single app-wide MediaPlayer-backed player.
 *
 * State is an explicit [PlaybackStatus] lifecycle plus a separate user intent
 * ([PlaybackState.playWhenReady]). Audio focus never starts a new item by itself:
 * transient loss only resumes playback that was already running and only if the user
 * has not paused; permanent loss and user pause require a fresh explicit play action.
 * Completion intentionally stops at the final position instead of advancing to the
 * next item, so generated speech cannot start a different history item without a tap.
 */
class AudioPlayer(
    context: Context,
    private val messages: UiMessageBus,
    private val diagnostics: DiagnosticsLogStore? = null,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var queue: List<PlaybackItem> = emptyList()
    private var index: Int = -1
    private var ticker: Job? = null
    private var prepared = false
    private var pendingSeekMs: Long? = null
    private var hasAudioFocus = false
    private var pausedForFocusLoss = false
    private var ducked = false
    private var volumeBeforeDuck = 1f
    private var bufferingStartedAtMs = 0L

    // Playback diagnostics timestamps (elapsedRealtime, milliseconds).
    private var requestedAtMs = 0L
    private var prepareStartedAtMs = 0L
    private var preparedAtMs = 0L
    private var seekStartedAtMs = 0L
    private var seekTargetMs = 0L

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener { change -> onFocusChange(change) }
            .build()
    }

    /** Play or pause [item]; starting a different item replaces the queue. */
    fun toggle(item: PlaybackItem, queue: List<PlaybackItem> = listOf(item)) {
        val current = _state.value
        if (current.item?.tag == item.tag && current.status != PlaybackStatus.IDLE) {
            // While preparing with play intent, showsPause is true so the tap cancels
            // auto-start instead of being silently ignored.
            if (current.showsPause) pause() else resume()
        } else {
            play(item, queue)
        }
    }

    fun play(item: PlaybackItem, newQueue: List<PlaybackItem> = listOf(item)) {
        val targetQueue = if (newQueue.any { it.tag == item.tag }) newQueue else listOf(item)
        val targetIndex = targetQueue.indexOfFirst { it.tag == item.tag }.coerceAtLeast(0)
        if (!item.file.exists() || !item.file.isFile) {
            failBeforePrepare(item, targetQueue, targetIndex, "音声ファイルが見つかりません")
            return
        }
        if (!requestAudioFocus()) {
            logPlayback("playback.focus_denied", listOf("request=play"))
            messages.show("他のアプリが音声を再生中のため開始できません")
            return
        }
        val switching = _state.value.item != null
        releaseMediaPlayer()

        queue = targetQueue
        index = targetIndex
        prepared = false
        pendingSeekMs = null
        pausedForFocusLoss = false
        ducked = false
        bufferingStartedAtMs = 0L
        val now = elapsed()
        requestedAtMs = now
        prepareStartedAtMs = now
        preparedAtMs = 0L
        seekStartedAtMs = 0L

        _state.value = PlaybackState(
            item = item,
            status = PlaybackStatus.PREPARING,
            playWhenReady = true,
            positionMs = 0L,
            durationMs = 0L,
            queueSize = queue.size,
            queueIndex = index,
            errorMessage = null,
        )
        logPlayback(
            "playback.prepare_started",
            listOf("switching=$switching", "queue_index=${index + 1}/${queue.size}"),
        )

        val player = try {
            MediaPlayer()
        } catch (e: Exception) {
            failBeforePrepare(item, targetQueue, targetIndex, "再生機器を初期化できませんでした")
            return
        }
        mediaPlayer = player
        try {
            player.setAudioAttributes(audioAttributes)
            player.setDataSource(item.file.absolutePath)
            player.setOnPreparedListener { preparedPlayer ->
                if (mediaPlayer !== preparedPlayer) return@setOnPreparedListener
                handlePrepared(preparedPlayer)
            }
            player.setOnCompletionListener { completedPlayer ->
                if (mediaPlayer !== completedPlayer) return@setOnCompletionListener
                handleCompletion(completedPlayer)
            }
            player.setOnErrorListener { failedPlayer, what, extra ->
                if (mediaPlayer === failedPlayer) {
                    failPlayback(
                        failedPlayer,
                        "音声を再生できませんでした ($what/$extra)",
                    )
                }
                true
            }
            player.setOnSeekCompleteListener { seekPlayer ->
                if (mediaPlayer !== seekPlayer) return@setOnSeekCompleteListener
                handleSeekComplete()
            }
            player.setOnInfoListener { infoPlayer, what, _ ->
                if (mediaPlayer === infoPlayer) handlePlayerInfo(what)
                false
            }
            player.prepareAsync()
        } catch (t: Throwable) {
            failPlayback(player, "音声を再生できませんでした: ${t.message ?: "不明なエラー"}")
        }
    }

    private fun failBeforePrepare(
        item: PlaybackItem,
        targetQueue: List<PlaybackItem>,
        targetIndex: Int,
        message: String,
    ) {
        releaseMediaPlayer()
        pausedForFocusLoss = false
        ducked = false
        abandonAudioFocus()
        queue = targetQueue
        index = targetIndex
        _state.value = PlaybackState(
            item = item,
            status = PlaybackStatus.ERROR,
            playWhenReady = false,
            positionMs = 0L,
            durationMs = 0L,
            queueSize = queue.size,
            queueIndex = targetIndex,
            errorMessage = message,
        )
        logPlayback("playback.error", listOf("reason=file_missing"), error = message)
        messages.show(message)
    }

    private fun handlePrepared(player: MediaPlayer) {
        prepared = true
        preparedAtMs = elapsed()
        val duration = runCatching { player.duration.toLong() }
            .getOrDefault(0L)
            .coerceAtLeast(0L)
        if (ducked) {
            runCatching { player.setVolume(DUCK_VOLUME, DUCK_VOLUME) }
        }
        _state.update { it.copy(durationMs = duration) }

        pendingSeekMs?.let { target ->
            pendingSeekMs = null
            issueSeek(player, target)
        }

        val state = _state.value
        val prepareMs = (preparedAtMs - prepareStartedAtMs).coerceAtLeast(0L)
        val requestToPreparedMs = (preparedAtMs - requestedAtMs).coerceAtLeast(0L)
        logPlayback(
            "playback.prepared",
            listOf(
                "prepare_ms=$prepareMs",
                "request_to_prepared_ms=$requestToPreparedMs",
                "duration_ms=$duration",
            ),
        )

        if (PlaybackPolicy.shouldStartWhenPrepared(state.playWhenReady, !pausedForFocusLoss)) {
            if (startPreparedPlayer(player)) {
                val delayAfterPrepare = (elapsed() - preparedAtMs).coerceAtLeast(0L)
                logPlayback(
                    "playback.started",
                    listOf(
                        "request_to_start_ms=${(elapsed() - requestedAtMs).coerceAtLeast(0L)}",
                        "prepared_to_start_ms=$delayAfterPrepare",
                        "duration_ms=$duration",
                    ),
                )
            }
        } else {
            _state.update { it.copy(status = PlaybackStatus.PAUSED) }
            logPlayback(
                "playback.paused_after_prepare",
                listOf(
                    "intent=${state.playWhenReady}",
                    "waiting_for_focus=$pausedForFocusLoss",
                ),
            )
        }
    }

    private fun handleCompletion(player: MediaPlayer) {
        if (mediaPlayer !== player) return
        stopTicker()
        pausedForFocusLoss = false
        // Restore any ducked volume before clearing the flag so a replay is not stuck quiet.
        restoreVolumeAfterDuck()
        bufferingStartedAtMs = 0L
        abandonAudioFocus()
        val duration = _state.value.durationMs
        _state.update {
            it.copy(
                status = PlaybackStatus.COMPLETED,
                playWhenReady = false,
                positionMs = if (duration > 0L) duration else it.positionMs,
                errorMessage = null,
            )
        }
        logPlayback("playback.completed", listOf("duration_ms=$duration"))
    }

    private fun handleSeekComplete() {
        val started = seekStartedAtMs
        seekStartedAtMs = 0L
        if (started > 0L) {
            val elapsedMs = (elapsed() - started).coerceAtLeast(0L)
            logPlayback(
                "playback.seek_completed",
                listOf("seek_ms=$elapsedMs", "to_ms=$seekTargetMs"),
            )
        }
        val position = currentPositionMs()
        _state.update { it.copy(positionMs = position) }
    }

    private fun handlePlayerInfo(what: Int) {
        when (what) {
            MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                bufferingStartedAtMs = elapsed()
                logPlayback("playback.buffering", listOf("phase=start"))
            }
            MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                val started = bufferingStartedAtMs
                bufferingStartedAtMs = 0L
                val bufferedMs = if (started > 0L) {
                    (elapsed() - started).coerceAtLeast(0L)
                } else {
                    -1L
                }
                logPlayback("playback.buffering", listOf("phase=end", "buffer_ms=$bufferedMs"))
            }
            MediaPlayer.MEDIA_INFO_AUDIO_NOT_PLAYING -> {
                logPlayback("playback.audio_stalled")
            }
        }
    }

    fun pause() {
        val current = _state.value
        if (current.status == PlaybackStatus.IDLE) return
        pausedForFocusLoss = false
        when (current.status) {
            PlaybackStatus.PREPARING -> {
                _state.update { it.copy(playWhenReady = false) }
                abandonAudioFocus()
                logPlayback("playback.pause", listOf("phase=preparing", "reason=user"))
            }
            PlaybackStatus.PLAYING -> {
                val player = mediaPlayer
                val pauseResult = runCatching { player?.pause() }
                if (pauseResult.isFailure && player != null) {
                    failPlayback(
                        player,
                        "一時停止できませんでした: ${pauseResult.exceptionOrNull()?.message ?: "不明なエラー"}",
                    )
                    return
                }
                val position = currentPositionMs()
                stopTicker()
                _state.update {
                    it.copy(
                        status = PlaybackStatus.PAUSED,
                        playWhenReady = false,
                        positionMs = position,
                    )
                }
                abandonAudioFocus()
                logPlayback(
                    "playback.pause",
                    listOf("phase=playing", "reason=user", "position_ms=$position"),
                )
            }
            else -> {
                val hadIntent = current.playWhenReady
                _state.update { it.copy(playWhenReady = false) }
                abandonAudioFocus()
                if (hadIntent) {
                    logPlayback("playback.pause", listOf("reason=user"))
                }
            }
        }
    }

    fun resume() {
        val current = _state.value
        val item = current.item ?: return
        if (current.status == PlaybackStatus.PLAYING) return
        if (pausedForFocusLoss) {
            // A transient interruption is still active. Do not start audio over the
            // interrupting app; keep the intent so focus gain can resume safely.
            _state.update { it.copy(playWhenReady = true) }
            logPlayback("playback.resume_waiting_for_focus")
            messages.show("他の音声の割り込みが終了すると再開します")
            return
        }
        if (!requestAudioFocus()) {
            logPlayback("playback.focus_denied", listOf("request=resume"))
            messages.show("他のアプリが音声を再生中のため再開できません")
            return
        }
        restoreVolumeAfterDuck()
        requestedAtMs = elapsed()
        pausedForFocusLoss = false
        if (current.status == PlaybackStatus.PREPARING && mediaPlayer != null) {
            _state.update { it.copy(playWhenReady = true) }
            logPlayback("playback.resume_pending_prepare")
            return
        }
        if (!prepared || mediaPlayer == null) {
            // Failed/corrupt attempt or missing prepared player: reopen from the start.
            play(item, queue)
            return
        }
        startPreparedResume(fromFocusGain = false)
    }

    private fun startPreparedResume(fromFocusGain: Boolean) {
        val current = _state.value
        val player = mediaPlayer ?: return
        if (current.status == PlaybackStatus.PLAYING) return
        if (current.status == PlaybackStatus.PREPARING) {
            _state.update { it.copy(playWhenReady = true) }
            return
        }
        if (!prepared) return
        var target = current.positionMs
        if (PlaybackPolicy.shouldRestartFromBeginning(current.status) ||
            (current.durationMs > 0L && target >= current.durationMs - 100L)
        ) {
            target = 0L
            issueSeek(player, 0L)
            _state.update { it.copy(positionMs = 0L) }
        }
        if (startPreparedPlayer(player)) {
            _state.update { it.copy(playWhenReady = true, errorMessage = null) }
            val now = elapsed()
            logPlayback(
                if (fromFocusGain) "playback.focus_gain_resumed" else "playback.resumed",
                listOf(
                    "from_ms=$target",
                    "request_to_start_ms=${(now - requestedAtMs).coerceAtLeast(0L)}",
                ),
            )
        }
    }

    /**
     * Starts an already prepared MediaPlayer. A thrown start or a player that still
     * reports not-playing becomes ERROR; it is never optimistically shown as playing.
     */
    private fun startPreparedPlayer(player: MediaPlayer): Boolean {
        if (mediaPlayer !== player || !prepared) return false
        return try {
            player.start()
            if (!player.isPlaying) {
                failPlayback(player, "音声の再生を開始できませんでした")
                return false
            }
            _state.update {
                it.copy(
                    status = PlaybackStatus.PLAYING,
                    playWhenReady = true,
                    errorMessage = null,
                )
            }
            startTicker()
            true
        } catch (t: Throwable) {
            failPlayback(player, "音声を再生できませんでした: ${t.message ?: "不明なエラー"}")
            false
        }
    }

    fun seekTo(positionMs: Long) {
        val current = _state.value
        if (current.item == null || current.status == PlaybackStatus.ERROR) return
        val target = if (current.durationMs > 0L) {
            positionMs.coerceIn(0L, current.durationMs)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        val player = mediaPlayer
        if (!prepared || player == null) {
            pendingSeekMs = target
            _state.update { it.copy(positionMs = target) }
            logPlayback("playback.seek_requested", listOf("queued=true", "to_ms=$target"))
            return
        }
        if (current.status == PlaybackStatus.COMPLETED) {
            // Seeking after completion keeps the user at the chosen point and requires
            // an explicit play tap; it must not look complete at the new position.
            _state.update {
                it.copy(
                    status = PlaybackStatus.PAUSED,
                    playWhenReady = false,
                    positionMs = target,
                )
            }
        } else {
            _state.update { it.copy(positionMs = target) }
        }
        issueSeek(player, target)
        logPlayback("playback.seek_requested", listOf("queued=false", "to_ms=$target"))
    }

    private fun issueSeek(player: MediaPlayer, targetMs: Long) {
        seekStartedAtMs = elapsed()
        seekTargetMs = targetMs
        runCatching { player.seekTo(targetMs, MediaPlayer.SEEK_PREVIOUS_SYNC) }
            .onFailure {
                seekStartedAtMs = 0L
                logPlayback(
                    "playback.error",
                    listOf("phase=seek", "to_ms=$targetMs"),
                    error = it.message ?: "seek failed",
                )
            }
    }

    fun next() = skip(1)

    fun previous() = skip(-1)

    private fun skip(delta: Int) {
        if (queue.size <= 1) return
        // Keep the existing wrap-around behavior for manual previous/next only.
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
        val hadItem = _state.value.item != null
        releaseMediaPlayer()
        stopTicker()
        prepared = false
        pendingSeekMs = null
        pausedForFocusLoss = false
        ducked = false
        bufferingStartedAtMs = 0L
        queue = emptyList()
        index = -1
        abandonAudioFocus()
        _state.value = PlaybackState()
        if (hadItem) logPlayback("playback.stop")
    }

    fun release() = stop()

    private fun failPlayback(player: MediaPlayer, message: String) {
        // A replaced player was already released; its failure must not stop the new item.
        if (mediaPlayer !== player) return
        releaseMediaPlayer()
        pausedForFocusLoss = false
        ducked = false
        bufferingStartedAtMs = 0L
        abandonAudioFocus()
        _state.update {
            it.copy(
                status = PlaybackStatus.ERROR,
                playWhenReady = false,
                errorMessage = message,
            )
        }
        logPlayback("playback.error", error = message)
        messages.show(message)
    }

    private fun releaseMediaPlayer() {
        stopTicker()
        val player = mediaPlayer
        mediaPlayer = null
        prepared = false
        pendingSeekMs = null
        seekStartedAtMs = 0L
        if (player != null) {
            // release is valid even during prepareAsync; querying/stopping is not safe there.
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
                if (_state.value.status != PlaybackStatus.PLAYING) break
                val duration = _state.value.durationMs
                if (duration <= 0L) {
                    delay(300)
                    continue
                }
                val position = currentPositionMs().coerceIn(0L, max(duration, 0L))
                _state.update { current ->
                    if (current.status == PlaybackStatus.PLAYING &&
                        current.positionMs != position
                    ) {
                        current.copy(positionMs = position)
                    } else {
                        current
                    }
                }
                // 250 ms keeps the seek bar and clocks responsive without recomposing
                // every frame. Position updates are skipped when unchanged.
                delay(TICKER_MS)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun requestAudioFocus(): Boolean {
        val manager = audioManager ?: run {
            hasAudioFocus = true
            return true
        }
        if (hasAudioFocus) return true
        val granted =
            manager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) hasAudioFocus = true
        return granted
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        hasAudioFocus = false
        runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
    }

    private fun restoreVolumeAfterDuck() {
        if (!ducked) return
        ducked = false
        runCatching { mediaPlayer?.setVolume(volumeBeforeDuck, volumeBeforeDuck) }
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> handlePermanentFocusLoss()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> handleTransientFocusLoss()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> handleDuck()
            AudioManager.AUDIOFOCUS_GAIN -> handleFocusGain()
        }
    }

    private fun handlePermanentFocusLoss() {
        val current = _state.value
        val hadItem = current.item != null
        val wasPlaying = current.status == PlaybackStatus.PLAYING
        pausedForFocusLoss = false
        restoreVolumeAfterDuck()
        if (wasPlaying) {
            runCatching { mediaPlayer?.pause() }
            val position = currentPositionMs()
            stopTicker()
            _state.update {
                it.copy(
                    status = PlaybackPolicy.statusAfterPermanentLoss(it.status),
                    playWhenReady = false,
                    positionMs = position,
                )
            }
        } else if (hadItem) {
            _state.update { it.copy(playWhenReady = false) }
        }
        // Permanent loss revokes focus; the next play must request it again.
        abandonAudioFocus()
        if (hadItem) {
            logPlayback(
                "playback.focus",
                listOf("change=loss", "was_playing=$wasPlaying", "intent=false"),
            )
        }
    }

    private fun handleTransientFocusLoss() {
        val current = _state.value
        if (current.item == null) return
        if (current.status == PlaybackStatus.COMPLETED ||
            current.status == PlaybackStatus.ERROR
        ) {
            logPlayback("playback.focus", listOf("change=loss_transient", "ignored=true"))
            return
        }
        pausedForFocusLoss = true
        val wasPlaying = current.status == PlaybackStatus.PLAYING
        if (wasPlaying) {
            runCatching { mediaPlayer?.pause() }
            val position = currentPositionMs()
            stopTicker()
            _state.update {
                it.copy(
                    status = PlaybackPolicy.statusAfterTransientLoss(it.status),
                    // Keep the user's intent. Explicit pause clears playWhenReady.
                    playWhenReady = it.playWhenReady,
                    positionMs = position,
                )
            }
        }
        logPlayback(
            "playback.focus",
            listOf(
                "change=loss_transient",
                "was_playing=$wasPlaying",
                "intent=${_state.value.playWhenReady}",
            ),
        )
    }

    private fun handleDuck() {
        val current = _state.value
        if (current.item == null) return
        if (current.status != PlaybackStatus.PLAYING &&
            current.status != PlaybackStatus.PREPARING
        ) {
            return
        }
        if (ducked) return
        ducked = true
        volumeBeforeDuck = 1f
        runCatching { mediaPlayer?.setVolume(DUCK_VOLUME, DUCK_VOLUME) }
        logPlayback("playback.focus", listOf("change=duck"))
    }

    private fun handleFocusGain() {
        restoreVolumeAfterDuck()
        val current = _state.value
        val shouldResume =
            PlaybackPolicy.shouldAutoResumeAfterFocusGain(current.playWhenReady, pausedForFocusLoss)
        if (pausedForFocusLoss) pausedForFocusLoss = false
        if (current.item != null) {
            logPlayback(
                "playback.focus",
                listOf(
                    "change=gain",
                    "auto_resume=$shouldResume",
                    "intent=${current.playWhenReady}",
                ),
            )
        }
        if (shouldResume) {
            requestedAtMs = elapsed()
            startPreparedResume(fromFocusGain = true)
        }
    }

    private fun logPlayback(
        event: String,
        extra: List<String> = emptyList(),
        error: String? = null,
    ) {
        val store = diagnostics ?: return
        val current = _state.value
        val fields = buildList {
            add("state=${current.status.name.lowercase()}")
            if (current.item != null) {
                add("queue_index=${current.queueIndex + 1}/${current.queueSize}")
            }
            addAll(extra)
        }
        store.append(
            DiagnosticsEvent(
                kind = event,
                selectedEngine = "",
                actualEngine = "",
                codec = "",
                modelInfo = "",
                error = error?.let(::sanitisePlaybackError),
                extra = fields,
            ),
        )
    }

    /** Playback diagnostics must never leak absolute file paths from exception text. */
    private fun sanitisePlaybackError(raw: String): String =
        raw.replace(Regex("(?<![A-Za-z0-9])/[^\\s\"']+"), "<path>")

    private fun elapsed(): Long = SystemClock.elapsedRealtime()

    private companion object {
        const val DUCK_VOLUME = 0.3f
        const val TICKER_MS = 250L
    }
}
