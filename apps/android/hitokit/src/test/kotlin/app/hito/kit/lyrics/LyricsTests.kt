package app.hito.kit.lyrics

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val providers =
        """{"recording_id":"r1","items":[{"observation_id":"o1","installation_id":"i1","installation_revision":3,"provider_recording":{"installation_id":"i1","provider_id":"p1"},"label":"Fixture Lyrics"}]}"""

    private fun lyrics(fake: FakeServer): Lyrics =
        Lyrics(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun timedLinesComeFromTheFirstProvider() = runTest {
        val ready =
            """{"status":"ready","recording_id":"r1","observation_id":"o1","document_digest":"d","document":{"recording":{"installation_id":"i1","provider_id":"p1"},"lyrics":{"id":"l1","rendition_id":"x","lines":[{"start_ms":0,"end_ms":1000,"text":"First line"},{"start_ms":1000,"end_ms":2000,"text":"Second line"}]}}}"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/providers" to FakeServer.Answer.Json(200, providers),
                "POST /api/v1/recordings/r1/lyrics" to FakeServer.Answer.Json(200, ready)
            )
        )
        val found = lyrics(fake).load("r1")
        assertEquals(
            LyricsResult.Lines(
                listOf(
                    LyricLine(start = 0.0, end = 1.0, text = "First line"),
                    LyricLine(start = 1.0, end = 2.0, text = "Second line")
                ),
                from = "Fixture Lyrics"
            ),
            found
        )
        val request = fake.requests.last()
        assertEquals("o1", request.jsonObject!!["observation_id"]?.jsonPrimitive?.content)
        assertEquals(3, request.jsonObject!!["installation_revision"]?.jsonPrimitive?.int)
    }

    @Test
    fun noProviderMeansNoLyricsWithoutAsking() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/providers" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","items":[]}"""
                )
            )
        )
        assertEquals(LyricsResult.None, lyrics(fake).load("r1"))
        assertEquals(1, fake.requests.size)
    }

    @Test
    fun aTrackWithNoLyricsProvidersHasNoLyrics() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/providers" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        assertEquals(LyricsResult.None, lyrics(fake).load("r1"))
    }

    @Test
    fun aProviderWithoutTheseLyricsSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/providers" to FakeServer.Answer.Json(200, providers),
                "POST /api/v1/recordings/r1/lyrics" to FakeServer.Answer.Json(200, """{"status":"unavailable"}""")
            )
        )
        assertEquals(LyricsResult.None, lyrics(fake).load("r1"))
    }
}
