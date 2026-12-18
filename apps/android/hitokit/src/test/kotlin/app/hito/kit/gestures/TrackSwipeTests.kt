package app.hito.kit.gestures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackSwipeTests {
    private val width: Double = 340.0

    private fun swiped(
        x: Double,
        hasNext: Boolean = true,
        hasPrevious: Boolean = true
    ): TrackSwipe {
        val swipe = TrackSwipe(hasNext = hasNext, hasPrevious = hasPrevious)
        swipe.drag(x = x)
        return swipe
    }

    @Test
    fun theCoverFollowsTheFinger() {
        assertEquals(-80.0, swiped(-80.0).offset, 0.0)
        assertEquals(80.0, swiped(80.0).offset, 0.0)
    }

    @Test
    fun aLongSwipeLeftPlaysTheNextTrack() {
        assertEquals(TrackSwipe.Turn.NEXT, swiped(-width * 0.3).turn(velocity = 0.0, width = width))
    }

    @Test
    fun aLongSwipeRightPlaysThePreviousTrack() {
        assertEquals(TrackSwipe.Turn.PREVIOUS, swiped(width * 0.3).turn(velocity = 0.0, width = width))
    }

    @Test
    fun aShortSlowSwipeSpringsBack() {
        assertNull(swiped(-60.0).turn(velocity = -200.0, width = width))
        assertNull(swiped(60.0).turn(velocity = 200.0, width = width))
    }

    @Test
    fun aShortFastFlickTurns() {
        assertEquals(TrackSwipe.Turn.NEXT, swiped(-50.0).turn(velocity = -900.0, width = width))
        assertEquals(TrackSwipe.Turn.PREVIOUS, swiped(50.0).turn(velocity = 900.0, width = width))
    }

    @Test
    fun aTwitchIsNotAFlick() {
        assertNull(swiped(-20.0).turn(velocity = -3000.0, width = width))
    }

    @Test
    fun aLongSwipePushedBackSpringsBack() {
        assertNull(swiped(-width / 2.0).turn(velocity = 600.0, width = width))
        assertNull(swiped(width / 2.0).turn(velocity = -600.0, width = width))
    }

    @Test
    fun theEndOfTheQueueHolds() {
        val swipe = swiped(-200.0, hasNext = false)
        assertEquals(-200.0 * TrackSwipe.EDGE_RESISTANCE, swipe.offset, 0.0)
        assertNull(swipe.turn(velocity = -2000.0, width = width))
    }

    @Test
    fun withNoEarlierTrackTheCoverResistsAndPreviousStillRestarts() {
        val swipe = swiped(200.0, hasPrevious = false)
        assertEquals(200.0 * TrackSwipe.EDGE_RESISTANCE, swipe.offset, 0.0)
        assertEquals(TrackSwipe.Turn.PREVIOUS, swipe.turn(velocity = 0.0, width = width))
    }

    @Test
    fun anUntouchedSwipeDoesNothing() {
        val swipe = TrackSwipe(hasNext = true, hasPrevious = true)
        assertEquals(0.0, swipe.offset, 0.0)
        assertNull(swipe.turn(velocity = 2000.0, width = width))
    }
}
