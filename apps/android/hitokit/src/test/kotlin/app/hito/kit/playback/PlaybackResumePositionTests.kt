package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackResumePositionTests {
    @Test
    fun aRequestedPositionBelongsOnlyToItsRecording() {
        val resume = PlaybackResumePosition()
        resume.set(80.0, forRecordingId = "a")
        assertEquals(80.0, resume.position(forRecordingId = "a")!!, 0.0)

        resume.set(30.0, forRecordingId = "b")
        assertNull(resume.position(forRecordingId = "a"))
        assertEquals(30.0, resume.position(forRecordingId = "b")!!, 0.0)
        resume.clear()
        assertNull(resume.position(forRecordingId = "b"))
    }
}
