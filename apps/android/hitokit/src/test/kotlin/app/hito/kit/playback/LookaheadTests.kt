package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LookaheadTests {
    private val upcoming: List<String> = listOf("b", "c", "d", "e")

    @Test
    fun aMissedTrackIsTriedOnceMoreAndPlaysWhenTheRetryFindsIt() {
        val ahead = Lookahead()
        assertEquals("b", ahead.target(upcoming))
        assertEquals(0.5, ahead.missed("b", Lookahead.Miss.NoSource(retryable = true))!!, 0.0)
        assertEquals("b", ahead.target(upcoming))
        ahead.found("b")
        assertEquals("b", ahead.target(upcoming))
        assertEquals(0, ahead.passing(upcoming, on = Lookahead.Move.ENDED))
    }

    @Test
    fun aTrackStillMissingAfterItsRetryIsPassedAtTheEndWithoutASearchAndTheOneAfterIsPrepared() {
        val ahead = Lookahead()
        assertEquals(0.5, ahead.missed("b", Lookahead.Miss.NoSource(retryable = true))!!, 0.0)
        assertNull(ahead.missed("b", Lookahead.Miss.NoSource(retryable = true)))
        assertEquals("c", ahead.target(upcoming))
        assertEquals(1, ahead.passing(upcoming, on = Lookahead.Move.ENDED))
    }

    @Test
    fun aTrackNoServiceKnowsIsNotTriedAgain() {
        val ahead = Lookahead()
        assertNull(ahead.missed("b", Lookahead.Miss.NoSource(retryable = false)))
        assertEquals("c", ahead.target(upcoming))
        assertEquals(1, ahead.passing(upcoming, on = Lookahead.Move.ENDED))
    }

    @Test
    fun aTrackTheListenerChoosesStillGetsItsNormalSearch() {
        val ahead = Lookahead()
        ahead.missed("b", Lookahead.Miss.NoSource(retryable = false))
        assertEquals(0, ahead.passing(upcoming, on = Lookahead.Move.CHOSEN))
    }

    @Test
    fun severalTracksInARowWithNoSourceAreAllPassedAtTheEnd() {
        val ahead = Lookahead()
        ahead.missed("b", Lookahead.Miss.NoSource(retryable = true))
        ahead.missed("b", Lookahead.Miss.NoSource(retryable = true))
        assertEquals("c", ahead.target(upcoming))
        ahead.missed("c", Lookahead.Miss.NoSource(retryable = true))
        ahead.missed("c", Lookahead.Miss.NoSource(retryable = true))
        assertEquals("d", ahead.target(upcoming))
        ahead.found("d")
        assertEquals(2, ahead.passing(upcoming, on = Lookahead.Move.ENDED))
    }

    @Test
    fun whenNothingLeftHasASourceEveryTrackIsPassed() {
        val ahead = Lookahead()
        for (id in upcoming) {
            ahead.missed(id, Lookahead.Miss.NoSource(retryable = false))
        }
        assertNull(ahead.target(upcoming))
        assertEquals(upcoming.size, ahead.passing(upcoming, on = Lookahead.Move.ENDED))
    }

    @Test
    fun aFailureThatIsNotAMissingSourceStopsLookingAheadAndLeavesTheTrackForTheEnd() {
        val ahead = Lookahead()
        assertNull(ahead.missed("b", Lookahead.Miss.Inconclusive))
        assertNull(ahead.target(upcoming))
        assertEquals(0, ahead.passing(upcoming, on = Lookahead.Move.ENDED))
    }

    @Test
    fun aTrackMovedAheadOfAMissedOneIsPreparedFirst() {
        val ahead = Lookahead()
        ahead.missed("b", Lookahead.Miss.NoSource(retryable = false))
        assertEquals("x", ahead.target(listOf("x", "b", "c")))
        assertEquals(0, ahead.passing(listOf("x", "b", "c"), on = Lookahead.Move.ENDED))
    }

    @Test
    fun errorsAreReadAsAMissingSourceOnlyWhenTheSearchFoundNothing() {
        assertEquals(
            Lookahead.Miss.NoSource(retryable = true),
            Lookahead.Miss.from(Playback.Problem.NotFound("No source found", retryable = true))
        )
        assertEquals(
            Lookahead.Miss.NoSource(retryable = false),
            Lookahead.Miss.from(Playback.Problem.NotFound("No service knows this track", retryable = false))
        )
        assertEquals(
            Lookahead.Miss.NoSource(retryable = false),
            Lookahead.Miss.from(Playback.Problem.NoReadySource)
        )
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.NoAnswer))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.Refused(500)))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.Unexpected(503)))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.Refused(429)))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.SignedOut))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.Locked))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.Certificate))
        assertEquals(Lookahead.Miss.Inconclusive, Lookahead.Miss.from(HitoAPI.Problem.CredentialsRequired))
    }

    @Test
    fun theNoticeNamesWhatWasPassed() {
        assertEquals(
            "Fixture One has no source that plays right now.",
            Lookahead.notice(listOf("Fixture One"))
        )
        assertEquals(
            "Fixture One and Fixture Two have no source that plays right now.",
            Lookahead.notice(listOf("Fixture One", "Fixture Two"))
        )
        assertEquals(
            "Fixture One and 2 more tracks have no source that plays right now.",
            Lookahead.notice(listOf("Fixture One", "Fixture Two", "Fixture Three"))
        )
    }
}
