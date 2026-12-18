package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Track
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningHistoryTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun history(fake: FakeServer): ListeningHistory =
        ListeningHistory(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun row(id: String, position: Int): String =
        """{"id":"$id","title":"Song $id","inherited_title":"Song $id","inherited_artist":"Band","artist":"Band","album":null,"release_id":null,"duration_ms":200000,"position_ms":$position,"speed":1.0,"updated_at":1700000000,"available":true,"plays_from_services":false,"liked":false}"""

    private fun entry(positionMs: Int, durationMs: Int): ListeningHistory.Entry = ListeningHistory.Entry(
        track = Track(
            id = "r1",
            title = "Song",
            artist = "Band",
            album = null,
            releaseId = null,
            durationMs = durationMs,
            available = true,
            playsFromServices = false,
            liked = false
        ),
        positionMs = positionMs
    )

    @Test
    fun historyListsRecentPlaysWithWhereTheyStopped() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/activity" to FakeServer.Answer.Json(
                    200,
                    """{"history":[${row("r1", position = 61000)},${row("r2", position = 0)}]}"""
                ),
                "GET /api/v1/history/preferences" to FakeServer.Answer.Json(200, """{"enabled":true}""")
            )
        )
        val found = history(fake).load()
        assertEquals(listOf("r1", "r2"), found.entries.map { it.track.id })
        assertEquals(listOf(61000, 0), found.entries.map { it.positionMs })
        assertTrue(found.enabled)
        assertEquals("2 recently played tracks", found.summary)
    }

    @Test
    fun pausedHistorySaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/activity" to FakeServer.Answer.Json(
                    200,
                    """{"history":[${row("r1", position = 0)}]}"""
                ),
                "GET /api/v1/history/preferences" to FakeServer.Answer.Json(200, """{"enabled":false}""")
            )
        )
        val found = history(fake).load()
        assertFalse(found.enabled)
        assertEquals("1 recently played track", found.summary)
    }

    @Test
    fun completedHistoryStartsFromZeroWithinHalfASecondOfTheEnd() {
        assertEquals(0.0, entry(positionMs = 12_000, durationMs = 12_000).resumePosition, 0.0)
        assertEquals(0.0, entry(positionMs = 12_006, durationMs = 12_000).resumePosition, 0.0)
        assertEquals(0.0, entry(positionMs = 19_500, durationMs = 20_000).resumePosition, 0.0)
    }

    @Test
    fun historyKeepsPartialAndUnknownDurationPositions() {
        assertEquals(81.0, entry(positionMs = 81_000, durationMs = 90_000).resumePosition, 0.0)
        assertEquals(19.499, entry(positionMs = 19_499, durationMs = 20_000).resumePosition, 0.0)
        assertEquals(12.345, entry(positionMs = 12_345, durationMs = 0).resumePosition, 0.0)
    }
}
