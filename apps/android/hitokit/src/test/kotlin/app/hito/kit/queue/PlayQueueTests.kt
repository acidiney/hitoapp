package app.hito.kit.queue

import app.hito.kit.catalog.Playlist
import app.hito.kit.library.Track
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQueueTests {
    private fun track(id: String): Track = Track(
        id = id,
        title = id,
        artist = "Fixture Band",
        album = null,
        releaseId = null,
        durationMs = 1000,
        available = true,
        playsFromServices = false,
        liked = false
    )

    private val tracks: List<Track>
        get() = listOf("a", "b", "c", "d").map(::track)

    @Test
    fun startingFromATrackPlaysItThenTheRestOfTheList() {
        val queue = PlayQueue()
        queue.start(tracks, at = 1, from = "Liked tracks")
        assertEquals("b", queue.current?.id)
        assertEquals(listOf("c", "d"), queue.upNext.map { it.id })
        assertEquals("Liked tracks", queue.context)
    }

    @Test
    fun aQueueRemembersThePlaylistItStartedFromUntilAnotherListStarts() {
        val queue = PlayQueue()
        val playlist = Playlist(id = "p1", name = "Late night", kind = Playlist.Kind.LOCAL)
        queue.start(tracks, at = 0, from = playlist.name, playlist = playlist)
        assertEquals(playlist, queue.playlist)
        queue.start(tracks, at = 0, from = "Fixture Album")
        assertNull(queue.playlist)
    }

    @Test
    fun tracksYouQueuePlayBeforeTheRestOfTheList() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        queue.playNext(track("x"))
        assertEquals(listOf("x"), queue.queued.map { it.id })
        assertEquals("x", queue.advance()?.id)
        assertEquals("b", queue.advance()?.id)
        assertTrue(queue.queued.isEmpty())
    }

    @Test
    fun goingBackReturnsToThePreviousTrackInTheList() {
        val queue = PlayQueue()
        queue.start(tracks, at = 2, from = "Fixture Album")
        assertEquals("b", queue.back()?.id)
        assertEquals(listOf("c", "d"), queue.upNext.map { it.id })
    }

    @Test
    fun previousGoesBackOnlyNearTheStartOfATrack() {
        val queue = PlayQueue()
        queue.start(tracks, at = 2, from = "Fixture Album")
        assertEquals("b", queue.preceding(atSeconds = 0.0)?.id)
        assertEquals("b", queue.preceding(atSeconds = PlayQueue.RESTARTS_AFTER)?.id)
        assertNull(queue.preceding(atSeconds = PlayQueue.RESTARTS_AFTER + 0.5))
        assertEquals("c", queue.current?.id)
    }

    @Test
    fun theFirstTrackHasNothingBeforeIt() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        assertNull(queue.preceding(atSeconds = 0.0))
    }

    @Test
    fun theEndOfTheListStopsWithoutWrapping() {
        val queue = PlayQueue()
        queue.start(tracks, at = 3, from = "Fixture Album")
        assertNull(queue.advance())
        assertEquals("d", queue.current?.id)
    }

    @Test
    fun clearingUpcomingKeepsWhatIsPlaying() {
        val queue = PlayQueue()
        queue.start(tracks, at = 1, from = "Fixture Album")
        queue.playNext(track("x"))
        queue.clearUpcoming()
        assertEquals("b", queue.current?.id)
        assertTrue(queue.upNext.isEmpty())
        assertTrue(queue.queued.isEmpty())
    }

    @Test
    fun removingOneUpcomingTrackLeavesTheOthers() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        queue.playNext(track("x"))
        queue.remove(upcomingId = "c")
        queue.remove(upcomingId = "x")
        assertTrue(queue.queued.isEmpty())
        assertEquals(listOf("b", "d"), queue.upNext.map { it.id })
    }

    @Test
    fun tracksWithoutASourceStayInTheListSoThePlayerCanFindOne() {
        val queue = PlayQueue()
        val base = track("b")
        val silent = Track(
            id = base.id,
            title = base.title,
            artist = base.artist,
            album = null,
            releaseId = null,
            durationMs = 1000,
            available = false,
            playsFromServices = false,
            liked = false
        )
        queue.start(listOf(track("a"), silent, track("c")), at = 0, from = "Fixture Album")
        assertEquals(listOf("b", "c"), queue.upNext.map { it.id })
    }

    @Test
    fun theFollowingTrackIsWhatPlaysNextWithoutMovingTheQueue() {
        val queue = PlayQueue()
        queue.start(tracks, at = 2, from = "Fixture Album")
        assertEquals("d", queue.following?.id)
        queue.playNext(track("x"))
        assertEquals("x", queue.following?.id)
        assertEquals("c", queue.current?.id)
        queue.clearUpcoming()
        assertNull(queue.following)
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        assertEquals("a", queue.following?.id)
        queue.repeatMode = PlayQueue.RepeatMode.TRACK
        assertEquals("c", queue.following?.id)
    }

    @Test
    fun theProductionFollowingTrackChangesWhenAQueueEditInvalidatesTheStagedTarget() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        val current = queue.current!!.id
        val staged = queue.following!!
        assertEquals("b", staged.id)
        queue.playNext(track("x"))
        assertEquals(current, queue.current?.id)
        assertEquals("x", queue.following?.id)
        assertNotEquals(staged, queue.following)

        queue.clearUpcoming()
        assertEquals(current, queue.current?.id)
        assertNull(queue.following)
    }

    @Test
    fun advancingAtEndPromotesTheProductionFollowingTrackExactlyOnce() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        val staged = queue.following!!
        assertEquals(staged, queue.advance())
        assertEquals(staged, queue.current)
        assertEquals("c", queue.advance()?.id)
    }

    @Test
    fun upcomingTracksAreInTheOrderTheQueueAdvancesThrough() {
        val queue = PlayQueue()
        queue.start(tracks, at = 1, from = "Fixture Album")
        queue.playNext(track("x"))
        assertEquals(listOf("x", "c", "d"), queue.upcoming.map { it.id })
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        assertEquals(listOf("x", "c", "d", "a"), queue.upcoming.map { it.id })
        val walked = queue.upcoming.map { queue.advance()?.id ?: "" }
        assertEquals(listOf("x", "c", "d", "a"), walked)
        queue.repeatMode = PlayQueue.RepeatMode.TRACK
        assertTrue(queue.upcoming.isEmpty())
    }

    @Test
    fun playedTracksAreTheOnesBeforeTheCurrentOne() {
        val queue = PlayQueue()
        queue.start(tracks, at = 2, from = "Fixture Album")
        assertEquals(listOf("a", "b"), queue.played.map { it.id })
    }

    @Test
    fun tappingATrackInTheQueuePlaysItFromThere() {
        val queue = PlayQueue()
        queue.start(tracks, at = 2, from = "Fixture Album")
        assertEquals("a", queue.jump(toId = "a")?.id)
        assertTrue(queue.played.isEmpty())
        assertEquals(listOf("b", "c", "d"), queue.upNext.map { it.id })
        queue.playNext(track("x"))
        assertEquals("x", queue.jump(toId = "x")?.id)
        assertTrue(queue.queued.isEmpty())
        assertEquals("b", queue.advance()?.id)
        assertNull(queue.jump(toId = "missing"))
    }

    @Test
    fun failureWalkFromTheLastTrackChecksEarlierTracksOnceAndPreservesRepeatList() {
        val queue = PlayQueue()
        queue.start(tracks, at = 3, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        val failures = PlayQueue.FailureWalk()

        assertEquals("a", failures.advanceAfterFailure(queue)?.id)
        assertEquals("b", failures.advanceAfterFailure(queue)?.id)
        assertEquals("c", failures.advanceAfterFailure(queue)?.id)
        assertNull(failures.advanceAfterFailure(queue))
        assertEquals("c", queue.current?.id)
        assertEquals(PlayQueue.RepeatMode.LIST, queue.repeatMode)
    }

    @Test
    fun failureWalkDoesNotWrapWhenRepeatIsOff() {
        val queue = PlayQueue()
        queue.start(tracks, at = 3, from = "Fixture Album")
        val failures = PlayQueue.FailureWalk()

        assertNull(failures.advanceAfterFailure(queue))
        assertEquals("d", queue.current?.id)
        assertEquals(PlayQueue.RepeatMode.OFF, queue.repeatMode)
    }

    @Test
    fun failureWalkStopsImmediatelyWhenRepeatingOneTrack() {
        val queue = PlayQueue()
        queue.start(tracks, at = 2, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.TRACK
        val failures = PlayQueue.FailureWalk()

        assertNull(failures.advanceAfterFailure(queue))
        assertEquals("c", queue.current?.id)
        assertEquals("c", queue.advance()?.id)
    }

    @Test
    fun failureWalkCountsDuplicateEntriesBeforeAPlayableTrack() {
        val queue = PlayQueue()
        queue.start(listOf(track("a"), track("b"), track("b"), track("c")), at = 1, from = "Fixture Album")
        val failures = PlayQueue.FailureWalk()

        assertEquals("b", failures.advanceAfterFailure(queue)?.id)
        assertEquals("c", failures.advanceAfterFailure(queue)?.id)
        assertNull(failures.advanceAfterFailure(queue))
    }

    @Test
    fun failureWalkIncludesQueuedTracksWhenTheCurrentTrackWasPoppedFromTheQueue() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        queue.playNext(track("x"))
        queue.playNext(track("y"))
        assertEquals("x", queue.advance()?.id)
        val failures = PlayQueue.FailureWalk()

        assertEquals("y", failures.advanceAfterFailure(queue)?.id)
        assertEquals("b", failures.advanceAfterFailure(queue)?.id)
        assertEquals("c", failures.advanceAfterFailure(queue)?.id)
        assertEquals("d", failures.advanceAfterFailure(queue)?.id)
        assertEquals("a", failures.advanceAfterFailure(queue)?.id)
        assertNull(failures.advanceAfterFailure(queue))
    }

    @Test
    fun resettingAFailureWalkAllowsAnotherFullAttemptAfterManualRetryOrProgress() {
        val queue = PlayQueue()
        queue.start(tracks, at = 0, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        val failures = PlayQueue.FailureWalk()

        assertEquals("b", failures.advanceAfterFailure(queue)?.id)
        failures.reset()
        assertEquals("c", failures.advanceAfterFailure(queue)?.id)
        assertEquals("d", failures.advanceAfterFailure(queue)?.id)
        assertEquals("a", failures.advanceAfterFailure(queue)?.id)
        assertNull(failures.advanceAfterFailure(queue))
    }

    @Test
    fun aQueueEditRefreshesTheBoundedFailureWalk() {
        val queue = PlayQueue()
        queue.start(listOf(track("a"), track("b")), at = 0, from = "Fixture Album")
        val failures = PlayQueue.FailureWalk()

        assertEquals("b", failures.advanceAfterFailure(queue)?.id)
        assertNull(failures.advanceAfterFailure(queue))
        queue.playNext(track("c"))
        failures.reset()
        assertEquals("c", failures.advanceAfterFailure(queue)?.id)
    }

    @Test
    fun shuffleNeverBringsBackSongsAlreadyHeard() {
        val songs = (0 until 12).map { track("s$it") }
        val queue = PlayQueue()
        queue.start(songs, at = 2, from = "Fixture Album")
        val heard = mutableListOf(queue.current!!.id)
        repeat(4) { heard += queue.advance()!!.id }

        queue.setShuffle(true)

        assertEquals("s6", queue.current?.id)
        assertEquals(heard.dropLast(1), queue.played.map { it.id })
        while (true) heard += (queue.advance() ?: break).id
        assertEquals(songs.size, heard.size)
        assertEquals(songs.map { it.id }.toSet(), heard.toSet())
    }

    @Test
    fun turningShuffleOffAndOnKeepsHeardSongsOut() {
        val songs = (0 until 12).map { track("s$it") }
        val queue = PlayQueue()
        queue.start(songs, at = 0, from = "Fixture Album")
        queue.setShuffle(true)
        val heard = mutableListOf(queue.current!!.id)
        repeat(5) { heard += queue.advance()!!.id }
        queue.setShuffle(false)
        queue.setShuffle(true)
        while (true) heard += (queue.advance() ?: break).id
        assertEquals(songs.size, heard.size)
        assertEquals(songs.size, heard.toSet().size)
    }

    @Test
    fun shufflingDuringAPlayNextSongKeepsThePlaceInTheList() {
        val queue = PlayQueue()
        queue.start(listOf("a", "b", "c", "d").map(::track), at = 1, from = "Fixture Album")
        queue.playNext(track("d"))
        assertEquals("d", queue.advance()?.id)
        queue.setShuffle(true)
        assertEquals("d", queue.current?.id)
        assertEquals(listOf("a", "b", "c", "d"), queue.list.map { it.id }.sorted())
        assertEquals(setOf("a", "c"), queue.upNext.map { it.id }.toSet())
        queue.setShuffle(false)
        assertEquals(listOf("c", "d"), queue.upNext.map { it.id })
    }

    @Test
    fun goingBackToAShuffledSongDoesNotReplayTheOnesAfterIt() {
        val queue = PlayQueue()
        queue.start((0 until 10).map { track("s$it") }, at = 0, from = "Fixture Album")
        queue.setShuffle(true)
        repeat(5) { queue.advance() }
        val left = queue.upNext.map { it.id }
        assertEquals("s0", queue.jump("s0")?.id)
        assertEquals("s0", queue.current?.id)
        assertEquals(left, queue.upNext.map { it.id })
    }

    @Test
    fun aRepeatedListMixesEverySongAgain() {
        val queue = PlayQueue()
        queue.start(listOf("a", "b", "c", "d").map(::track), at = 0, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        repeat(4) { queue.advance() }
        queue.setShuffle(true)
        assertEquals("a", queue.current?.id)
        assertEquals(setOf("b", "c", "d"), queue.upNext.map { it.id }.toSet())
    }

    @Test
    fun aRestoredQueueRemembersWhatWasHeard() {
        val queue = PlayQueue()
        queue.start(listOf("a", "b", "c", "d").map(::track), at = 2, from = "Fixture Album", heard = listOf("a", "c"))
        assertEquals(listOf("a", "c"), queue.heard)
        queue.setShuffle(true)
        assertEquals(listOf("a"), queue.played.map { it.id })
        assertEquals(setOf("b", "d"), queue.upNext.map { it.id }.toSet())
    }

    @Test
    fun shuffleKeepsTheCurrentTrackAndMixesOnlyWhatComesNext() {
        val queue = PlayQueue()
        val five = listOf("a", "b", "c", "d", "e").map(::track)
        queue.start(five, at = 1, from = "Fixture Album")
        val random = Random(0x9E37_79B9_7F4A_7C15uL.toLong())
        queue.setShuffle(true, random = random)
        assertEquals("b", queue.current?.id)
        assertEquals(setOf("c", "d", "e", "a"), queue.upNext.map { it.id }.toSet())
        assertNotEquals(listOf("c", "d", "e", "a"), queue.upNext.map { it.id })
        queue.setShuffle(false, random = random)
        assertEquals("b", queue.current?.id)
        assertEquals(listOf("c", "d", "e"), queue.upNext.map { it.id })
    }

    @Test
    fun repeatingTheListStartsAgainAfterTheLastTrack() {
        val queue = PlayQueue()
        val five = listOf("a", "b", "c", "d", "e").map(::track)
        queue.start(five, at = 4, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.LIST
        assertEquals("a", queue.advance()?.id)
    }

    @Test
    fun repeatingOneTrackPlaysItAgain() {
        val queue = PlayQueue()
        val five = listOf("a", "b", "c", "d", "e").map(::track)
        queue.start(five, at = 2, from = "Fixture Album")
        queue.repeatMode = PlayQueue.RepeatMode.TRACK
        assertEquals("c", queue.advance()?.id)
        assertEquals(listOf("d", "e"), queue.upNext.map { it.id })
    }

    @Test
    fun upcomingTracksMoveUpAndDown() {
        val queue = PlayQueue()
        val five = listOf("a", "b", "c", "d", "e").map(::track)
        queue.start(five, at = 0, from = "Fixture Album")
        queue.move(upcomingId = "d", byOffset = -1)
        assertEquals(listOf("b", "d", "c", "e"), queue.upNext.map { it.id })
        queue.move(upcomingId = "d", byOffset = 1)
        queue.move(upcomingId = "e", byOffset = 1)
        assertEquals(listOf("b", "c", "d", "e"), queue.upNext.map { it.id })
        queue.playNext(track("x"))
        queue.playNext(track("y"))
        queue.move(upcomingId = "y", byOffset = -1)
        assertEquals(listOf("y", "x"), queue.queued.map { it.id })
    }

    @Test
    fun aRemovedTrackCanBePutBack() {
        val queue = PlayQueue()
        val five = listOf("a", "b", "c", "d", "e").map(::track)
        queue.start(five, at = 0, from = "Fixture Album")
        queue.playNext(track("x"))
        val first = queue.remove(upcomingId = "c")!!
        val second = queue.remove(upcomingId = "x")!!
        assertEquals(listOf("b", "d", "e"), queue.upNext.map { it.id })
        queue.restore(second)
        queue.restore(first)
        assertEquals(listOf("x"), queue.queued.map { it.id })
        assertEquals(listOf("b", "c", "d", "e"), queue.upNext.map { it.id })
    }
}
