package app.hito.android.core

import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddress
import app.hito.kit.media.ArtworkRetrieval
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArtworkTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun artworkCacheTracksMissingAndRetiresCleanly() = runTest {
        var requests = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += 1
                return MockResponse().setResponseCode(404)
            }
        }
        val address = ServerAddress(server.url("/").toString().trimEnd('/'))
        val api = HitoAPI(address, token = "tok-1")
        val cache = ArtworkCache()
        val req = api.request(listOf("api", "v1", "recordings", "r-1", "artwork"))

        assertNull(cache.image(req))
        assertEquals(1, requests)

        assertNull(cache.image(req))
        assertEquals(1, requests)

        cache.forget(req)
        assertNull(cache.image(req))
        assertEquals(2, requests)

        cache.retire()
        assertTrue(cache.isRetired)
        assertNull(cache.image(req))
        assertEquals(2, requests)
    }

    @Test
    fun artworkRetriesTracksUnavailableAndIncrementsRevisionOnRetry() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/recordings/r-1/artwork/availability" ->
                        MockResponse().setResponseCode(200).setBody("""{"can_fetch":false}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val address = ServerAddress(server.url("/").toString().trimEnd('/'))
        val api = HitoAPI(address, token = "tok-1")
        val retries = ArtworkRetries()
        val path = listOf("api", "v1", "recordings", "r-1", "artwork")
        val subject = ArtworkRetrieval.Subject.fromPath(path)!!

        assertFalse(retries.fetched(subject, api))
        assertTrue(retries.isMissing(path))

        retries.retry(path)
        assertFalse(retries.isMissing(path))
        assertEquals(1, retries.revisions.value[subject])
    }
}
