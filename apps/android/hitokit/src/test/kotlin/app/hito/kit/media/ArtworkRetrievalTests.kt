package app.hito.kit.media

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkRetrievalTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun retrieval(fake: FakeServer): ArtworkRetrieval =
        ArtworkRetrieval(api = HitoAPI(address = address, token = "session-token-1", client = fake.client)) { }

    private fun receipt(status: String, kind: String = "recording_id", id: String = "r1"): String =
        """{"id":"job1","$kind":"$id","status":"$status","attempts":1,"created_at":1,"updated_at":2}"""

    @Test
    fun aCoverPathNamesWhatToFetch() {
        assertEquals(
            ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.RECORDING, id = "r1"),
            ArtworkRetrieval.Subject.fromPath(listOf("api", "v1", "recordings", "r1", "artwork"))
        )
        assertEquals(
            ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.RELEASE, id = "a1"),
            ArtworkRetrieval.Subject.fromPath(listOf("api", "v1", "releases", "a1", "artwork"))
        )
        assertEquals(
            ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.PLAYLIST, id = "p1"),
            ArtworkRetrieval.Subject.fromPath(listOf("api", "v1", "playlists", "p1", "artwork"))
        )
        assertNull(ArtworkRetrieval.Subject.fromPath(listOf("api", "v1", "podcasts", "s1", "artwork")))
    }

    @Test
    fun aMissingCoverIsFetchedAndFollowedUntilReady() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/artwork/availability" to FakeServer.Answer.Json(200, """{"can_fetch":true}"""),
                "POST /api/v1/recordings/r1/artwork/fetch" to FakeServer.Answer.Json(202, receipt("queued")),
                "GET /api/v1/artwork-fetches/job1" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(200, receipt("running")),
                        FakeServer.Answer.Json(200, receipt("ready"))
                    )
                )
            )
        )
        val outcome = retrieval(fake).retrieve(ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.RECORDING, id = "r1"))
        assertEquals(ArtworkRetrieval.Outcome.READY, outcome)
        assertEquals(2, fake.requests.count { "artwork-fetches" in it.line })
    }

    @Test
    fun noProviderMeansTheCoverIsUnavailableWithoutAFetch() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/releases/a1/artwork/availability" to FakeServer.Answer.Json(200, """{"can_fetch":false}""")
            )
        )
        assertEquals(
            ArtworkRetrieval.Outcome.UNAVAILABLE,
            retrieval(fake).retrieve(ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.RELEASE, id = "a1"))
        )
        assertFalse(fake.requests.any { "/fetch" in it.line })
    }

    @Test
    fun aFailedFetchIsReportedAsFailed() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playlists/p1/artwork/availability" to FakeServer.Answer.Json(200, """{"can_fetch":true}"""),
                "POST /api/v1/playlists/p1/artwork/fetch" to FakeServer.Answer.Json(
                    202,
                    receipt("failed", kind = "playlist_id", id = "p1")
                )
            )
        )
        assertEquals(
            ArtworkRetrieval.Outcome.FAILED,
            retrieval(fake).retrieve(ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.PLAYLIST, id = "p1"))
        )
    }

    @Test
    fun aBusyServerIsAskedAgainAfterAPause() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/artwork/availability" to FakeServer.Answer.Json(200, """{"can_fetch":true}"""),
                "POST /api/v1/recordings/r1/artwork/fetch" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(429, """{"error":"busy","code":"artwork_admission_busy"}"""),
                        FakeServer.Answer.Json(202, receipt("ready"))
                    )
                )
            )
        )
        assertEquals(
            ArtworkRetrieval.Outcome.READY,
            retrieval(fake).retrieve(ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.RECORDING, id = "r1"))
        )
    }

    @Test
    fun aReceiptForAnotherCoverIsRejected() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/artwork/availability" to FakeServer.Answer.Json(200, """{"can_fetch":true}"""),
                "POST /api/v1/recordings/r1/artwork/fetch" to FakeServer.Answer.Json(202, receipt("ready", id = "r2"))
            )
        )
        assertEquals(
            ArtworkRetrieval.Outcome.FAILED,
            retrieval(fake).retrieve(ArtworkRetrieval.Subject(kind = ArtworkRetrieval.Kind.RECORDING, id = "r1"))
        )
    }
}
