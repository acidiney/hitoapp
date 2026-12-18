package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackInterruptionTests {
    @Test
    fun aMatchedInterruptionResumesPriorPlaybackOnlyOnce() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertTrue(playback.mayPlay)
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertFalse(playback.mayPlay)
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertFalse(playback.mayPlay)
        assertEquals(PlaybackInterruption.Decision.RESUME, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertTrue(playback.mayPlay)
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
    }

    @Test
    fun anInterruptionDuringLoadingHoldsCompletionUntilResumeIsAllowed() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertFalse(playback.mayPlay)
        assertEquals(PlaybackInterruption.Decision.RESUME, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertTrue(playback.mayPlay)
    }

    @Test
    fun aPausedListenerDoesNotResumeWhenAnInterruptionEnds() {
        val playback = PlaybackInterruption()
        playback.requestPause()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertFalse(playback.mayPlay)
    }

    @Test
    fun aConfirmedEngineResumeRestoresOnlyAnActivePlaybackIntent() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertTrue(playback.canReconcilePlayingState(engineIsPlaying = true))
        assertFalse(playback.canReconcilePlayingState(engineIsPlaying = false))
        playback.requestPause()
        assertFalse(playback.canReconcilePlayingState(engineIsPlaying = true))
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertFalse(playback.canReconcilePlayingState(engineIsPlaying = true))
    }

    @Test
    fun anEndWithoutShouldResumeDoesNotKeepAStalePlaybackIntent() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = false))
        assertFalse(playback.mayPlay)
    }

    @Test
    fun anUnmatchedOrMissingInterruptionEventIsIgnored() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(null, shouldResume = true))
        assertTrue(playback.mayPlay)
    }

    @Test
    fun aPauseDuringInterruptionRevokesAutomaticResumeIntent() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        playback.requestPause()
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertFalse(playback.mayPlay)
    }

    @Test
    fun losingTheAudioRouteRevokesPendingPlaybackIntent() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertTrue(playback.hasPlaybackIntent)
        assertFalse(playback.mayPlay)
        playback.requestPause()
        assertFalse(playback.hasPlaybackIntent)
        assertTrue(playback.isInterrupted)
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertFalse(playback.mayPlay)
    }

    @Test
    fun invalidatingPlaybackMakesAStaleEndHarmless() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        playback.invalidate()
        assertEquals(PlaybackInterruption.Decision.IGNORED, playback.handle(PlaybackInterruption.Event.ENDED, shouldResume = true))
        assertFalse(playback.mayPlay)
    }

    @Test
    fun anExplicitPlayCanRecoverWhenTheSystemNeverSendsAnEndEvent() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertEquals(PlaybackInterruption.Decision.HOLD, playback.handle(PlaybackInterruption.Event.BEGAN))
        assertFalse(playback.mayPlay)
        playback.requestPlay()
        assertTrue(playback.mayPlay)
    }

    @Test
    fun anEndOfTrackHandoffCannotAutoplayAfterPause() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        playback.requestPause()
        assertFalse(playback.shouldPlayHandoff(ended = true, wasPlaying = true))
    }

    @Test
    fun anEndOfTrackHandoffAutoplaysOnlyWithPlaybackIntent() {
        val playback = PlaybackInterruption()
        playback.requestPlay()
        assertTrue(playback.shouldPlayHandoff(ended = true, wasPlaying = false))
        playback.requestPause()
        assertFalse(playback.shouldPlayHandoff(ended = false, wasPlaying = true))
    }
}
