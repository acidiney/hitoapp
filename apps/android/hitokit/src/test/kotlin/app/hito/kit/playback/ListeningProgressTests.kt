package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.media.AudiobookAnchor
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningProgressTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    @Test
    fun progressIsSavedAsASyncChangeFromThisDevice() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        val progress = ListeningProgress(
            api = HitoAPI(address = address, token = "session-token-1", client = fake.client),
            device = "device-1"
        )
        progress.save("r1", position = 42.75, speed = 1.0)
        val body = fake.requests.first().jsonObject!!
        assertEquals("device-1", body["device_id"]?.jsonPrimitive?.content)
        val action = body["operations"]!!.jsonArray[0].jsonObject["action"]!!.jsonObject
        assertEquals("progress_set", action["kind"]?.jsonPrimitive?.content)
        assertEquals("r1", action["recording_id"]?.jsonPrimitive?.content)
        assertEquals(42750, action["position_ms"]?.jsonPrimitive?.int)
        assertEquals(1.0, action["speed"]!!.jsonPrimitive.double, 0.0)
    }

    @Test
    fun anAudiobookChapterIsSavedWithItsProgress() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        val progress = ListeningProgress(
            api = HitoAPI(address = address, token = "session-token-1", client = fake.client),
            device = "d1"
        )
        progress.save(
            "r2",
            position = 12.5,
            speed = 1.0,
            chapter = AudiobookAnchor(audiobookId = "b1", entryId = "e2", recordingId = "r2")
        )
        val actions = fake.requests.first().jsonObject!!["operations"]!!.jsonArray
            .map { it.jsonObject["action"]!!.jsonObject }
        assertEquals(listOf("progress_set", "audiobook_chapter_set"), actions.map { it["kind"]?.jsonPrimitive?.content })
        val chapter = actions[1]["chapter"]!!.jsonObject
        assertEquals("b1", chapter["audiobook_id"]?.jsonPrimitive?.content)
        assertEquals("e2", chapter["entry_id"]?.jsonPrimitive?.content)
        assertEquals("r2", chapter["recording_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun aCheckpointIsTakenEveryTenSecondsOfListening() {
        val checkpoint = ProgressCheckpoint()
        assertNull(checkpoint.observe(0.0))
        assertNull(checkpoint.observe(9.5))
        assertEquals(10.2, checkpoint.observe(10.2)!!, 0.0)
        assertNull(checkpoint.observe(15.0))
        assertEquals(20.3, checkpoint.observe(20.3)!!, 0.0)
    }

    @Test
    fun pausingSavesWhereYouStoppedUnlessItIsAlreadySaved() {
        var checkpoint = ProgressCheckpoint()
        assertNull(checkpoint.settle(0.0))
        assertEquals(4.0, checkpoint.settle(4.0)!!, 0.0)
        assertNull(checkpoint.settle(4.0))
        checkpoint = ProgressCheckpoint()
        assertEquals(12.0, checkpoint.observe(12.0)!!, 0.0)
        assertNull(checkpoint.settle(12.0))
        assertEquals(13.0, checkpoint.settle(13.0)!!, 0.0)
    }

    @Test
    fun finishingSavesShortTracksAndIgnoresLateCallbacksUntilRestart() {
        val checkpoint = ProgressCheckpoint()
        assertEquals(8.4, checkpoint.finish(at = 8.4)!!, 0.0)
        assertNull(checkpoint.finish(at = 8.4))
        assertNull(checkpoint.observe(8.1))
        assertNull(checkpoint.settle(8.1))
        assertTrue(checkpoint.isFinished)
        checkpoint.presentedNewItem()
        assertEquals(10.0, checkpoint.observe(10.0)!!, 0.0)
    }

    @Test
    fun aFinishedCheckpointStaysClosedUntilANewItemIsPresented() {
        val checkpoint = ProgressCheckpoint()
        assertEquals(90.0, checkpoint.finish(at = 90.0)!!, 0.0)
        assertNull(checkpoint.observe(15.0))
        assertTrue(checkpoint.isFinished)
    }

    @Test
    fun loadingANewTrackDetachesThePreviousProgressUntilPresentation() {
        val checkpoint = ProgressCheckpoint()
        assertEquals(80.0, checkpoint.observe(80.0)!!, 0.0)
        checkpoint.waitingForNewItem()
        assertFalse(checkpoint.isFinished)
        assertNull(checkpoint.settle(30.0))
        checkpoint.presentedNewItem()
        assertEquals(30.0, checkpoint.settle(30.0)!!, 0.0)
    }

    @Test
    fun loadingANewTrackRetiresThePreviousFinishedState() {
        val checkpoint = ProgressCheckpoint()
        assertEquals(90.0, checkpoint.finish(at = 90.0)!!, 0.0)
        checkpoint.waitingForNewItem()
        assertFalse(checkpoint.isFinished)
        assertNull(checkpoint.observe(12.0))
        checkpoint.presentedNewItem()
        assertEquals(12.0, checkpoint.observe(12.0)!!, 0.0)
    }
}
