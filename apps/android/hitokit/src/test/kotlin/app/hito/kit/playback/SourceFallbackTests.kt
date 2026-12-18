package app.hito.kit.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceFallbackTests {
    @Test
    fun theFirstSourceIsAlwaysTried() {
        assertTrue(SourceFallback.allows(tried = 0, enabled = false))
        assertTrue(SourceFallback.allows(tried = 0, enabled = true))
    }

    @Test
    fun withFallbackOffAFailedSourceIsTheLastOne() {
        assertFalse(SourceFallback.allows(tried = 1, enabled = false))
    }

    @Test
    fun withFallbackOnUpToSixSourcesAreTriedLikeTheWeb() {
        assertTrue(SourceFallback.allows(tried = 5, enabled = true))
        assertFalse(SourceFallback.allows(tried = 6, enabled = true))
    }
}
