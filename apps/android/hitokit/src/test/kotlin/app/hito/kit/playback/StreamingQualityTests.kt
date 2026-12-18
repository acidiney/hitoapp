package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import java.util.UUID
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StreamingQualityTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val leaseId = "6f0b7c1e-0000-4000-8000-000000000001"
    private val head: String get() = "HEAD /api/v1/playback/leases/$leaseId/audio"

    private fun request(): AudioRequest = AudioRequest(
        leaseId = leaseId,
        recordingId = "r1",
        sourceId = "s1",
        sourceLabel = "Local file",
        url = "http://192.168.1.20:8080/api/v1/playback/leases/$leaseId/audio".toHttpUrl(),
        headers = mapOf("Authorization" to "Bearer session-token-1")
    )

    private fun playback(fake: FakeServer): Playback =
        Playback(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun theOriginalNeedsNoPreflight() = runTest {
        val fake = FakeServer(routes = emptyMap())
        val choice = playback(fake).stream(request(), quality = StreamingQuality.ORIGINAL, fromSeconds = 42.0)
        assertEquals(
            StreamChoice(
                url = request().url,
                quality = StreamingQuality.ORIGINAL,
                startOffset = 0.0,
                fallback = null
            ),
            choice
        )
        assertTrue(fake.requests.isEmpty())
    }

    @Test
    fun aConvertedLeaseStreamsFromTheTimeTheServerConfirms() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                head to FakeServer.Answer.Headed(
                    200,
                    "",
                    mapOf("X-Hito-Stream-Quality" to "saver", "X-Hito-Stream-Start-Ms" to "5000")
                )
            )
        )
        val choice = playback(fake).stream(request(), quality = StreamingQuality.SAVER, fromSeconds = 5.0004)
        assertEquals(StreamingQuality.SAVER, choice.quality)
        assertEquals(5.0, choice.startOffset, 0.0)
        assertNull(choice.fallback)
        assertEquals(listOf("quality", "start_ms"), choice.url.queryParameterNames.toList())
        assertEquals("saver", choice.url.queryParameter("quality"))
        assertEquals("5000", choice.url.queryParameter("start_ms"))
        val preflight = fake.requests.last()
        assertEquals("quality=saver&start_ms=5000", preflight.query)
        assertEquals("Bearer session-token-1", preflight.authorization)
    }

    @Test
    fun anOriginalAnswerFallsBackToTheOriginalWithAReason() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                head to FakeServer.Answer.Headed(200, "", mapOf("X-Hito-Stream-Quality" to "original"))
            )
        )
        val choice = playback(fake).stream(request(), quality = StreamingQuality.HIGH, fromSeconds = 0.0)
        assertEquals(
            StreamChoice(
                url = request().url,
                quality = StreamingQuality.ORIGINAL,
                startOffset = 0.0,
                fallback = StreamChoice.ORIGINAL_ONLY
            ),
            choice
        )
    }

    @Test
    fun aServerThatIgnoresQualityFallsBackToTheOriginal() = runTest {
        val fake = FakeServer(
            routes = mapOf(head to FakeServer.Answer.Headed(200, "", emptyMap()))
        )
        val choice = playback(fake).stream(request(), quality = StreamingQuality.HIGH, fromSeconds = 0.0)
        assertEquals(request().url, choice.url)
        assertEquals(StreamingQuality.ORIGINAL, choice.quality)
        assertEquals(StreamChoice.ORIGINAL_ONLY, choice.fallback)
    }

    @Test
    fun aMismatchedQualityIsNotTrusted() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                head to FakeServer.Answer.Headed(
                    200,
                    "",
                    mapOf("X-Hito-Stream-Quality" to "high", "X-Hito-Stream-Start-Ms" to "0")
                )
            )
        )
        val choice = playback(fake).stream(request(), quality = StreamingQuality.SAVER, fromSeconds = 0.0)
        assertEquals(StreamingQuality.ORIGINAL, choice.quality)
        assertEquals(request().url, choice.url)
    }

    @Test
    fun aRefusedPreflightFallsBackAndSignedOutStops() = runTest {
        val busy = FakeServer(routes = mapOf(head to FakeServer.Answer.Text(409, "")))
        assertEquals(
            StreamingQuality.ORIGINAL,
            playback(busy).stream(request(), quality = StreamingQuality.SAVER, fromSeconds = 3.0).quality
        )

        val signedOut = FakeServer(routes = mapOf(head to FakeServer.Answer.Text(401, "")))
        try {
            playback(signedOut).stream(request(), quality = StreamingQuality.SAVER, fromSeconds = 0.0)
            fail("Expected SignedOut")
        } catch (_: HitoAPI.Problem.SignedOut) {
        }

        val gone = FakeServer(routes = mapOf(head to FakeServer.Answer.Text(404, "")))
        try {
            playback(gone).stream(request(), quality = StreamingQuality.SAVER, fromSeconds = 0.0)
            fail("Expected Refused(404)")
        } catch (error: HitoAPI.Problem.Refused) {
            assertEquals(404, error.status)
        }
    }

    @Test
    fun serverAndRateLimitPreflightFailuresPropagate() = runTest {
        for (status in listOf(503, 504)) {
            val fake = FakeServer(routes = mapOf(head to FakeServer.Answer.Text(status, "Unavailable")))
            try {
                playback(fake).stream(request(), quality = StreamingQuality.HIGH, fromSeconds = 0.0)
                fail("Expected Unexpected($status)")
            } catch (error: HitoAPI.Problem.Unexpected) {
                assertEquals(status, error.status)
            }
        }
        val limited = FakeServer(routes = mapOf(head to FakeServer.Answer.Text(429, "Too many requests")))
        try {
            playback(limited).stream(request(), quality = StreamingQuality.HIGH, fromSeconds = 0.0)
            fail("Expected Refused(429)")
        } catch (error: HitoAPI.Problem.Refused) {
            assertEquals(429, error.status)
        }
    }

    @Test
    fun eachQualityHasTheSettingsLabel() {
        assertEquals(listOf("Original", "High", "Data saver"), StreamingQuality.entries.map { it.title })
        assertEquals(
            listOf("Original", "High · AAC 256 kbit/s", "Data saver · AAC 128 kbit/s"),
            StreamingQuality.entries.map { it.choice }
        )
        assertEquals(StreamingQuality.SAVER, StreamingQuality.entries.firstOrNull { it.rawValue == "saver" })
    }

    @Test
    fun theChoiceIsRememberedPerAccountAndDefaultsToOriginal() {
        val store = InMemoryKeyValueStore()
        val account = "streaming-${UUID.randomUUID()}"
        val other = "streaming-${UUID.randomUUID()}"
        assertEquals(StreamingQuality.ORIGINAL, StreamingQuality.preferred(store = store, account = account))
        StreamingQuality.setPreferred(StreamingQuality.SAVER, store = store, account = account)
        assertEquals(StreamingQuality.SAVER, StreamingQuality.preferred(store = store, account = account))
        assertEquals(StreamingQuality.ORIGINAL, StreamingQuality.preferred(store = store, account = other))
        StreamingQuality.setPreferred(StreamingQuality.ORIGINAL, store = store, account = account)
        assertEquals(StreamingQuality.ORIGINAL, StreamingQuality.preferred(store = store, account = account))
    }
}
