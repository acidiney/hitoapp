package app.hito.kit.gestures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PullDownTests {
    private val height: Double = 800.0

    private fun pulled(vararg moves: Pair<Double, Double>): PullDown {
        val pull = PullDown()
        for ((x, y) in moves) {
            pull.drag(x = x, y = y)
        }
        return pull
    }

    @Test
    fun aDownwardDragFollowsTheFinger() {
        val pull = pulled(2.0 to 12.0, 4.0 to 90.0)
        assertEquals(PullDown.Axis.VERTICAL, pull.axis)
        assertEquals(90.0, pull.offset, 0.0)
    }

    @Test
    fun nothingMovesBeforeTheDragPicksADirection() {
        val pull = pulled(3.0 to 6.0)
        assertNull(pull.axis)
        assertEquals(0.0, pull.offset, 0.0)
        assertFalse(pull.closes(velocity = 2000.0, height = height))
    }

    @Test
    fun aShortSlowDragSpringsBack() {
        val pull = pulled(0.0 to 20.0, 0.0 to 120.0)
        assertFalse(pull.closes(velocity = 200.0, height = height))
    }

    @Test
    fun aLongDragCloses() {
        val pull = pulled(0.0 to 20.0, 0.0 to height / 4.0)
        assertTrue(pull.closes(velocity = 0.0, height = height))
    }

    @Test
    fun aShortFastFlickCloses() {
        val pull = pulled(0.0 to 20.0, 0.0 to 60.0)
        assertTrue(pull.closes(velocity = 1200.0, height = height))
    }

    @Test
    fun aTwitchIsNotAFlick() {
        val pull = pulled(0.0 to 12.0)
        assertFalse(pull.closes(velocity = 3000.0, height = height))
    }

    @Test
    fun aLongDragPushedBackUpSpringsBack() {
        val pull = pulled(0.0 to 20.0, 0.0 to height / 2.0)
        assertFalse(pull.closes(velocity = -600.0, height = height))
    }

    @Test
    fun anUpwardDragDoesNotMoveThePlayer() {
        val pull = pulled(0.0 to -20.0, 0.0 to -200.0)
        assertEquals(PullDown.Axis.VERTICAL, pull.axis)
        assertEquals(0.0, pull.offset, 0.0)
        assertFalse(pull.closes(velocity = -1500.0, height = height))
    }

    @Test
    fun aSidewaysDragIsLeftForTheArtworkSwipe() {
        val pull = pulled(20.0 to 8.0, 60.0 to 200.0)
        assertEquals(PullDown.Axis.HORIZONTAL, pull.axis)
        assertEquals(0.0, pull.offset, 0.0)
        assertFalse(pull.closes(velocity = 2000.0, height = height))
    }

    @Test
    fun aDiagonalDragCountsAsVerticalOnlyWhenMostlyDown() {
        assertEquals(PullDown.Axis.VERTICAL, pulled(11.0 to 12.0).axis)
        assertEquals(PullDown.Axis.HORIZONTAL, pulled(12.0 to 11.0).axis)
    }
}
