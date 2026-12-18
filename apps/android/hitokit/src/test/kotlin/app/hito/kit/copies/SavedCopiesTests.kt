package app.hito.kit.copies

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SavedCopiesTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun copies(fake: FakeServer): SavedCopies =
        SavedCopies(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun statusJson(
        state: String,
        bytes: Long = 0,
        total: String = "null",
        error: String = "null",
        matches: Boolean = true
    ): String =
        """{"status":"$state","intent_id":"i1","recording_id":"r1","host_device_id":"server","choice_revision":1,"matches_source_choice":$matches,"bytes_received":$bytes,"total_bytes":$total,"error":$error,"source_id":"s1"}"""

    @Test
    fun aTrackWithoutACopyHasNone() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/download" to FakeServer.Answer.Json(404, """{"error":"not found"}"""))
        )
        assertNull(copies(fake).status("r1"))
    }

    @Test
    fun aCopyInProgressSaysHowFarItIs() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/download" to FakeServer.Answer.Json(
                    200,
                    statusJson("running", bytes = 1_000_000L, total = "4000000")
                )
            )
        )
        val copy = copies(fake).status("r1")!!
        assertEquals("Saving a copy on your server… 1.0 of 4.0 MB", copy.summary)
        assertEquals(0.25, copy.progress!!, 0.0)
        assertTrue(copy.transferring)
    }

    @Test
    fun eachStateHasPlainWording() {
        fun copy(state: SavedCopy.State, error: String? = null, matches: Boolean = true): SavedCopy =
            SavedCopy(
                intentId = "i1",
                state = state,
                error = error,
                bytesReceived = 0L,
                totalBytes = null,
                matchesSourceChoice = matches
            )

        assertEquals("Saved on your server. Plays from the copy when the service can't.", copy(SavedCopy.State.READY).summary)
        assertEquals(
            "A copy from a previous source is saved on your server.",
            copy(SavedCopy.State.READY, matches = false).summary
        )
        assertEquals("Waiting to save a copy.", copy(SavedCopy.State.QUEUED).summary)
        assertEquals(
            "Not enough disk space on your server. Hito will try again.",
            copy(SavedCopy.State.QUEUED, error = "insufficient_storage").summary
        )
        assertEquals(
            "The music service didn't deliver the audio. Hito will try again.",
            copy(SavedCopy.State.QUEUED, error = "provider_unavailable").summary
        )
        assertEquals("Checking the saved audio…", copy(SavedCopy.State.VERIFYING).summary)
        assertEquals("The copy wasn't saved. Remove it, then try again.", copy(SavedCopy.State.FAILED).summary)
        assertEquals("Saving a copy on your server…", copy(SavedCopy.State.RUNNING).summary)
        assertNull(copy(SavedCopy.State.RUNNING).progress)
    }

    @Test
    fun savingSendsARequestIdAndRemovingUsesTheIntent() = runTest {
        val request = UUID.fromString("7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11")
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/download" to FakeServer.Answer.Json(
                    202,
                    """{"request_id":"7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11","intent_id":"i1","recording_id":"r1"}"""
                ),
                "DELETE /api/v1/downloads/i1" to FakeServer.Answer.Text(204, "")
            )
        )
        assertEquals("i1", copies(fake).save("r1", request = request))
        copies(fake).remove("i1")
        assertEquals(request.toString().uppercase(), fake.requests.first().json?.get("request_id")?.uppercase())
        assertEquals(
            listOf("POST /api/v1/recordings/r1/download", "DELETE /api/v1/downloads/i1"),
            fake.requests.map { it.line }
        )
    }

    @Test
    fun aRefusedCopySaysWhyInTheServersWords() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/download" to FakeServer.Answer.Json(
                    409,
                    """{"error":"This source supports playback only. Downloads are unavailable."}"""
                )
            )
        )
        try {
            copies(fake).save("r1", request = UUID.randomUUID())
            fail("Expected Refused")
        } catch (error: SavedCopies.Refused) {
            assertEquals("This source supports playback only. Downloads are unavailable.", error.reason)
        }
    }
}
