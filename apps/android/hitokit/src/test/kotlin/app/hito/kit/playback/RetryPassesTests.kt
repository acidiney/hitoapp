package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetryPassesTests {
    @Test
    fun anUnavailableTrackGetsThreePassesWithAShortWaitBetween() {
        val passes = RetryPasses()
        assertEquals(1, passes.attempt)
        assertEquals(RetryPasses.Pass(attempt = 2, of = 3, wait = 0.5), passes.next())
        assertEquals(RetryPasses.Pass(attempt = 3, of = 3, wait = 1.0), passes.next())
        assertNull(passes.next())
        assertEquals(3, passes.attempt)
    }
}
