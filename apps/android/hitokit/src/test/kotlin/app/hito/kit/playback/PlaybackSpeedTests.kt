package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSpeedTests {
    @Test
    fun theChoicesMatchTheWebAndReadAsMultipliers() {
        assertEquals(listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0), PlaybackSpeed.choices)
        assertEquals(
            listOf("0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×"),
            PlaybackSpeed.choices.map(PlaybackSpeed::label)
        )
    }
}
