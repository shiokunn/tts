package dev.irodori.tts.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStateTest {

    private fun item(tag: String = "id1") = PlaybackItem(
        tag = tag,
        file = File("/tmp/$tag.wav"),
        title = "本文テキスト",
        subtitle = "Default Irodori",
    )

    @Test
    fun idleStateIsNotPlayingAndCannotSkip() {
        val state = PlaybackState()
        assertEquals(PlaybackStatus.IDLE, state.status)
        assertFalse(state.playing)
        assertFalse(state.preparing)
        assertFalse(state.showsPause)
        assertFalse(state.canSkip)
        assertNull(state.tag)
        assertEquals(0f, state.progress, 0f)
    }

    @Test
    fun preparingWithPlayIntentOffersPauseControlButIsNotPlaying() {
        val state = PlaybackState(
            item = item(),
            status = PlaybackStatus.PREPARING,
            playWhenReady = true,
            queueSize = 3,
            queueIndex = 1,
        )
        assertTrue(state.preparing)
        assertFalse("preparing must not be reported as actually playing", state.playing)
        assertTrue("a slow prepare must be cancellable", state.showsPause)
        assertTrue(state.canSkip)
    }

    @Test
    fun preparingAfterUserPauseOffersPlayControl() {
        val state = PlaybackState(
            item = item(),
            status = PlaybackStatus.PREPARING,
            playWhenReady = false,
        )
        assertTrue(state.preparing)
        assertFalse(state.showsPause)
    }

    @Test
    fun playingAndPausedStatesAreDistinct() {
        val playing = PlaybackState(
            item = item(),
            status = PlaybackStatus.PLAYING,
            playWhenReady = true,
            positionMs = 500L,
            durationMs = 2_000L,
        )
        assertTrue(playing.playing)
        assertTrue(playing.showsPause)
        assertEquals(0.25f, playing.progress, 0.0001f)

        val paused = playing.copy(
            status = PlaybackStatus.PAUSED,
            playWhenReady = false,
        )
        assertFalse(paused.playing)
        assertFalse(paused.showsPause)
        assertEquals(0.25f, paused.progress, 0.0001f)
    }

    @Test
    fun completedAndErrorAreNotPlaying() {
        val completed = PlaybackState(
            item = item(),
            status = PlaybackStatus.COMPLETED,
            playWhenReady = false,
            positionMs = 2_000L,
            durationMs = 2_000L,
        )
        assertFalse(completed.playing)
        assertFalse(completed.showsPause)
        assertEquals(1f, completed.progress, 0f)

        val error = PlaybackState(
            item = item(),
            status = PlaybackStatus.ERROR,
            playWhenReady = false,
            errorMessage = "音声ファイルが見つかりません",
        )
        assertFalse(error.playing)
        assertFalse(error.showsPause)
        assertEquals("音声ファイルが見つかりません", error.errorMessage)
        assertTrue(PlaybackPolicy.shouldRestartFromBeginning(PlaybackStatus.ERROR))
        assertTrue(PlaybackPolicy.shouldRestartFromBeginning(PlaybackStatus.COMPLETED))
        assertFalse(PlaybackPolicy.shouldRestartFromBeginning(PlaybackStatus.PAUSED))
    }

    @Test
    fun prepareAutoStartsOnlyWithIntentAndFocus() {
        assertTrue(PlaybackPolicy.shouldStartWhenPrepared(playWhenReady = true, focused = true))
        assertFalse(PlaybackPolicy.shouldStartWhenPrepared(playWhenReady = false, focused = true))
        assertFalse(PlaybackPolicy.shouldStartWhenPrepared(playWhenReady = true, focused = false))
    }

    @Test
    fun userPauseBeforeTransientLossNeverAutoResumes() {
        // User explicitly paused: playWhenReady is false, so even a stale focus flag
        // cannot produce automatic playback when focus returns.
        assertFalse(
            PlaybackPolicy.shouldAutoResumeAfterFocusGain(
                playWhenReady = false,
                pausedForFocusLoss = true,
            ),
        )
        assertFalse(
            PlaybackPolicy.shouldAutoResumeAfterFocusGain(
                playWhenReady = false,
                pausedForFocusLoss = false,
            ),
        )
    }

    @Test
    fun transientLossKeepsIntentAndPausesOnlyActivePlayback() {
        assertEquals(
            PlaybackStatus.PAUSED,
            PlaybackPolicy.statusAfterTransientLoss(PlaybackStatus.PLAYING),
        )
        assertEquals(
            PlaybackStatus.PREPARING,
            PlaybackPolicy.statusAfterTransientLoss(PlaybackStatus.PREPARING),
        )
        assertEquals(
            PlaybackStatus.COMPLETED,
            PlaybackPolicy.statusAfterTransientLoss(PlaybackStatus.COMPLETED),
        )
        assertTrue(
            PlaybackPolicy.shouldAutoResumeAfterFocusGain(
                playWhenReady = true,
                pausedForFocusLoss = true,
            ),
        )
        // Gain without a preceding loss pause must not start anything.
        assertFalse(
            PlaybackPolicy.shouldAutoResumeAfterFocusGain(
                playWhenReady = true,
                pausedForFocusLoss = false,
            ),
        )
    }

    @Test
    fun permanentLossPausesAndDoesNotAutoResume() {
        assertEquals(
            PlaybackStatus.PAUSED,
            PlaybackPolicy.statusAfterPermanentLoss(PlaybackStatus.PLAYING),
        )
        assertEquals(
            PlaybackStatus.PREPARING,
            PlaybackPolicy.statusAfterPermanentLoss(PlaybackStatus.PREPARING),
        )
        assertFalse(
            PlaybackPolicy.shouldAutoResumeAfterFocusGain(
                playWhenReady = false,
                pausedForFocusLoss = false,
            ),
        )
    }
}
