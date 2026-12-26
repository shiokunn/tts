package dev.irodori.tts.core

import java.io.File

/** One playable row shown by the mini player / Now Playing screen. */
data class PlaybackItem(
    val tag: String,
    val file: File,
    val title: String,
    val subtitle: String,
)

/**
 * Explicit playback lifecycle. `playing` answers "is audio actually being rendered?" and
 * must not be confused with the user's play/pause intent (`playWhenReady`).
 */
enum class PlaybackStatus {
    IDLE,
    PREPARING,
    PLAYING,
    PAUSED,
    COMPLETED,
    ERROR,
}

data class PlaybackState(
    val item: PlaybackItem? = null,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    /** User intent: true after play/resume, false after user pause, completion or error. */
    val playWhenReady: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queueSize: Int = 0,
    val queueIndex: Int = 0,
    val errorMessage: String? = null,
) {
    val tag: String? get() = item?.tag
    /** True only while MediaPlayer has actually started and is not paused. */
    val playing: Boolean get() = status == PlaybackStatus.PLAYING
    val preparing: Boolean get() = status == PlaybackStatus.PREPARING
    val canSkip: Boolean get() = queueSize > 1
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    /**
     * Play/pause control label. While preparing with play intent, the control must offer
     * pause so a slow prepare can be cancelled without starting audio later.
     */
    val showsPause: Boolean
        get() = PlaybackPolicy.showsPause(status, playWhenReady)
}

/**
 * Pure playback decisions shared by [AudioPlayer] and host-side tests. Keeping these out of
 * Android callbacks makes the user-intent/audio-focus rules independently verifiable.
 */
object PlaybackPolicy {
    fun showsPause(status: PlaybackStatus, playWhenReady: Boolean): Boolean =
        status == PlaybackStatus.PLAYING ||
            (status == PlaybackStatus.PREPARING && playWhenReady)

    /** A prepare completion may auto-start only with both user intent and audio focus. */
    fun shouldStartWhenPrepared(playWhenReady: Boolean, focused: Boolean): Boolean =
        playWhenReady && focused

    /**
     * Transient focus loss is the only case that auto-resumes. The user must still intend
     * to play (explicit pause sets playWhenReady=false) and the loss must have paused us.
     */
    fun shouldAutoResumeAfterFocusGain(
        playWhenReady: Boolean,
        pausedForFocusLoss: Boolean,
    ): Boolean = playWhenReady && pausedForFocusLoss

    /** Transient loss pauses active playback but keeps the intent to resume. */
    fun statusAfterTransientLoss(status: PlaybackStatus): PlaybackStatus = when (status) {
        PlaybackStatus.PLAYING -> PlaybackStatus.PAUSED
        else -> status
    }

    /** Permanent loss stops any auto-start/resume; a new explicit user play is required. */
    fun statusAfterPermanentLoss(status: PlaybackStatus): PlaybackStatus = when (status) {
        PlaybackStatus.PLAYING -> PlaybackStatus.PAUSED
        else -> status
    }

    /** A paused/error/completed player may be restarted by the user from the beginning. */
    fun shouldRestartFromBeginning(status: PlaybackStatus): Boolean =
        status == PlaybackStatus.COMPLETED || status == PlaybackStatus.ERROR
}

fun HistoryEntry.toPlaybackItem(): PlaybackItem = PlaybackItem(
    tag = id,
    file = File(audioPath),
    title = text,
    subtitle = engineLabel,
)

fun List<HistoryEntry>.toPlaybackQueue(): List<PlaybackItem> = map { it.toPlaybackItem() }
