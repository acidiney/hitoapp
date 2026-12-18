package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcePreparationTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun preparation(fake: FakeServer): SourcePreparation =
        SourcePreparation(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun preparingAsksOnceWithAFreshRequest() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/s2/preparation" to FakeServer.Answer.Json(
                    202,
                    """{"request_id":"x","preparation_id":"p","recording_id":"r1","source_id":"s2"}"""
                )
            )
        )
        preparation(fake).start("r1", source = "s2")
        assertTrue(AccountPlaybackStorage.isValidUuid(fake.requests.first().json?.get("request_id") ?: ""))
    }

    @Test
    fun theStatusReadsLikeTheWeb() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/sources/s2/preparation" to FakeServer.Answer.Json(
                    200,
                    """{"preparation_id":"p","recording_id":"r1","source_id":"s2","phase":"preparing","progress_basis_points":4250,"eta_seconds":12,"reason":null,"next_check_at":null,"created_at":1,"updated_at":2}"""
                )
            )
        )
        val status = preparation(fake).status("r1", source = "s2")
        assertEquals("Preparing audio…", status?.message)
        assertEquals(42, status?.percent)
        assertEquals("Estimated time remaining: 12 seconds.", status?.eta)
        assertEquals(false, status?.finished)
    }

    @Test
    fun aBlockedPreparationSaysWhy() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/sources/s2/preparation" to FakeServer.Answer.Json(
                    200,
                    """{"preparation_id":"p","recording_id":"r1","source_id":"s2","phase":"blocked","progress_basis_points":null,"eta_seconds":null,"reason":"authorization_required","next_check_at":null,"created_at":1,"updated_at":2}"""
                )
            )
        )
        val status = preparation(fake).status("r1", source = "s2")
        assertEquals("Audio preparation is blocked.", status?.message)
        assertEquals("Reconnect your music service to continue.", status?.reason)
        assertEquals(true, status?.finished)
    }

    @Test
    fun noPreparationYetIsNotAnError() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/sources/s2/preparation" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        assertNull(preparation(fake).status("r1", source = "s2"))
    }
}
