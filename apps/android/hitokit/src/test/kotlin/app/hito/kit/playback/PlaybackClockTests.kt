package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackClockTests {
    @Test
    fun aStreamLengthCloseToTheLibraryOneIsTrusted() {
        assertEquals(175.0, PlaybackClock.length(stream = 175.0, listed = 172.0), 0.0)
    }

    @Test
    fun aStreamThatClaimsTwiceItsLengthIsHalved() {
        assertEquals(259.0, PlaybackClock.length(stream = 518.0, listed = 259.0), 0.0)
        assertEquals(184.5, PlaybackClock.length(stream = 369.0, listed = 172.0), 0.0)
    }

    @Test
    fun aStreamLengthFarFromTheLibraryOneIsNotTrusted() {
        assertEquals(172.0, PlaybackClock.length(stream = 900.0, listed = 172.0), 0.0)
    }

    @Test
    fun withoutALibraryLengthTheStreamIsUsed() {
        assertEquals(200.0, PlaybackClock.length(stream = 200.0, listed = 0.0), 0.0)
    }

    @Test
    fun playingPastTheRealLengthOfALongerStreamIsTheEnd() {
        assertTrue(PlaybackClock.pastTheEnd(position = 185.0, length = 184.5, stream = 369.0))
        assertFalse(PlaybackClock.pastTheEnd(position = 120.0, length = 184.5, stream = 369.0))
        assertFalse(PlaybackClock.pastTheEnd(position = 185.0, length = 185.0, stream = 185.0))
    }
}
