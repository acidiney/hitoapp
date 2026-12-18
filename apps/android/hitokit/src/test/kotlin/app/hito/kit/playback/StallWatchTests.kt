package app.hito.kit.playback

import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.DurationUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StallWatchTests {
    private val start: ElapsedTime = ElapsedTime(Duration.ZERO)

    private fun at(seconds: Double): ElapsedTime =
        start + (seconds * 1000.0).roundToLong().milliseconds

    private val deadline: Double
        get() = StallWatch.DEADLINE.toDouble(DurationUnit.SECONDS)

    @Test
    fun aWaitingPlayerShowsBufferingAndTellsTheLockScreenItStopped() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.PLAYING, at = at(0.0))
        assertFalse(watch.buffering)
        assertEquals(1.5, watch.rate(atSpeed = 1.5), 0.0)
        watch.observe(StallWatch.Engine.WAITING, at = at(1.0))
        assertTrue(watch.buffering)
        assertEquals(0.0, watch.rate(atSpeed = 1.5), 0.0)
        watch.observe(StallWatch.Engine.PLAYING, at = at(2.0))
        assertFalse(watch.buffering)
        assertEquals(1.0, watch.rate(atSpeed = 1.0), 0.0)
    }

    @Test
    fun aPausedPlayerIsNeitherBufferingNorPlaying() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        watch.observe(StallWatch.Engine.STOPPED, at = at(1.0))
        assertFalse(watch.buffering)
        assertEquals(0.0, watch.rate(atSpeed = 1.0), 0.0)
        assertNull(watch.due)
        assertNull(watch.step(at = at(100.0)))
    }

    @Test
    fun aReadyItemPausedDuringNaturalHandoffIsStillStartingRatherThanSystemPaused() {
        assertEquals(
            StallWatch.Engine.WAITING,
            StallWatch.pausedItem(readyToPlay = true, handoffPending = true)
        )
        assertEquals(
            StallWatch.Engine.STOPPED,
            StallWatch.pausedItem(readyToPlay = true, handoffPending = false)
        )
        assertEquals(
            StallWatch.Engine.WAITING,
            StallWatch.pausedItem(readyToPlay = false, handoffPending = false)
        )
    }

    @Test
    fun aStallPastTheDeadlineRebuildsOnce() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.PLAYING, at = at(0.0))
        watch.observe(StallWatch.Engine.WAITING, at = at(10.0))
        assertEquals(at(10.0 + deadline), watch.due)
        assertNull(watch.step(at = at(10.0 + deadline - 1.0)))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(10.0 + deadline)))
        assertNull(watch.step(at = at(10.0 + deadline + 1.0)))
        assertTrue(watch.buffering)
    }

    @Test
    fun aRebuildThatDoesNotPlayMovesToTheNextSource() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(deadline)))
        watch.rebuilt(StallWatch.Reach.ANSWERED, at = at(deadline + 1.0))
        assertNull(watch.step(at = at(2 * deadline)))
        assertEquals(StallWatch.Step.NEXT_SOURCE, watch.step(at = at(2 * deadline + 1.0)))
    }

    @Test
    fun aRebuildThatPlaysOnlyBrieflyStillMovesOnAtTheNextStall() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(deadline)))
        watch.observe(StallWatch.Engine.PLAYING, at = at(deadline + 1.0))
        watch.observe(StallWatch.Engine.WAITING, at = at(deadline + 3.0))
        assertEquals(StallWatch.Step.NEXT_SOURCE, watch.step(at = at(2 * deadline + 3.0)))
    }

    @Test
    fun steadyPlayingAfterARebuildEarnsAnotherRebuild() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(deadline)))
        watch.observe(StallWatch.Engine.PLAYING, at = at(deadline + 1.0))
        watch.observe(StallWatch.Engine.WAITING, at = at(3 * deadline))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(4 * deadline)))
    }

    @Test
    fun aFailedItemIsRebuiltBeforeHitoMovesOn() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.PLAYING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.failed(at = at(1.0)))
        assertEquals(StallWatch.Step.NEXT_SOURCE, watch.failed(at = at(2.0)))
    }

    @Test
    fun anUnreachableServerKeepsTheSourceAndIsAskedAgainEachDeadline() {
        val watch = StallWatch()
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(deadline)))
        watch.rebuilt(StallWatch.Reach.UNREACHABLE, at = at(deadline + 20.0))
        assertTrue(watch.buffering)
        assertNull(watch.step(at = at(2 * deadline + 19.0)))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(2 * deadline + 20.0)))
        watch.rebuilt(StallWatch.Reach.ANSWERED, at = at(2 * deadline + 21.0))
        assertEquals(StallWatch.Step.NEXT_SOURCE, watch.step(at = at(3 * deadline + 21.0)))
    }

    @Test
    fun aServerThatStaysUnreachableEndsTheWait() {
        val watch = StallWatch()
        val wait = StallWatch.SERVER_WAIT.toDouble(DurationUnit.SECONDS)
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(deadline)))
        watch.rebuilt(StallWatch.Reach.UNREACHABLE, at = at(deadline))
        var now = deadline
        val steps = mutableListOf<StallWatch.Step>()
        while (now < deadline + wait + 2 * deadline) {
            now += deadline
            val step = watch.step(at = at(now)) ?: continue
            steps.add(step)
            if (step == StallWatch.Step.GIVE_UP) break
            watch.rebuilt(StallWatch.Reach.UNREACHABLE, at = at(now))
        }
        assertEquals(StallWatch.Step.GIVE_UP, steps.last())
        assertTrue(steps.dropLast(1).all { it == StallWatch.Step.REBUILD })
        assertTrue(now >= deadline + wait)
    }

    @Test
    fun playingAgainForgetsTheUnreachableServer() {
        val watch = StallWatch()
        val wait = StallWatch.SERVER_WAIT.toDouble(DurationUnit.SECONDS)
        watch.observe(StallWatch.Engine.WAITING, at = at(0.0))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(deadline)))
        watch.rebuilt(StallWatch.Reach.UNREACHABLE, at = at(deadline))
        watch.observe(StallWatch.Engine.PLAYING, at = at(deadline + 2.0))
        watch.observe(StallWatch.Engine.WAITING, at = at(deadline + wait))
        assertEquals(StallWatch.Step.REBUILD, watch.step(at = at(2 * deadline + wait)))
    }
}
