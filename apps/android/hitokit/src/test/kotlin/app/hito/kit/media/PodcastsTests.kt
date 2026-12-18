package app.hito.kit.media

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Track
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class PodcastsTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun podcasts(fake: FakeServer): Podcasts =
        Podcasts(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun recording(id: String, duration: Int = 3_600_000): String =
        """{"id":"$id","title":"Episode $id","inherited_title":"Episode $id","inherited_artist":"Show","artist":"Show","album":null,"release_id":null,"duration_ms":$duration,"available":true,"plays_from_services":false,"liked":false}"""

    @Test
    fun subscriptionsShowTheirFeedState() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/podcasts" to FakeServer.Answer.Json(
                    200,
                    """[{"subscription_id":"s1","title":"Fixture Show","refresh_pending":false,"refresh_failed":false,"content_revision":3,"last_refreshed_at":1700000000},{"subscription_id":"s2","title":null,"refresh_pending":true,"refresh_failed":false,"content_revision":0,"last_refreshed_at":null},{"subscription_id":"s3","title":"Broken","refresh_pending":false,"refresh_failed":true,"content_revision":1,"last_refreshed_at":1700000000}]"""
                )
            )
        )
        val found = podcasts(fake).subscriptions()
        assertEquals(listOf("Fixture Show", "Untitled podcast", "Broken"), found.map { it.name })
        assertEquals(listOf(null, "Checking feed…", "Last feed check failed"), found.map { it.status })
    }

    @Test
    fun subscribingSendsTheFeedAndChecksTheReceipt() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/podcasts" to FakeServer.Answer.Json(
                    202,
                    """{"request_id":"r1","subscription_id":"s9","job_id":"j1"}"""
                )
            )
        )
        val id = podcasts(fake).subscribe(feed = " https://feeds.example.test/show.xml ", request = "r1")
        assertEquals("s9", id)
        assertEquals("https://feeds.example.test/show.xml", fake.requests.first().jsonObject!!["feed_url"]?.jsonPrimitive?.content)

        val other = FakeServer(
            routes = mapOf(
                "POST /api/v1/podcasts" to FakeServer.Answer.Json(
                    202,
                    """{"request_id":"other","subscription_id":"s9","job_id":"j1"}"""
                )
            )
        )
        val thrown = runCatching {
            podcasts(other).subscribe(feed = "https://feeds.example.test/show.xml", request = "r1")
        }.exceptionOrNull()
        assertEquals(Podcasts.Problem.Mismatched, thrown)
    }

    @Test
    fun aRejectedFeedSaysWhy() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/podcasts" to FakeServer.Answer.Json(422, """{"error":"invalid"}""")))
        val thrown = runCatching { podcasts(fake).subscribe(feed = "nope", request = "r1") }.exceptionOrNull()
        assertEquals(Podcasts.Problem.Rejected, thrown)
    }

    @Test
    fun episodesPageWithTheirSavedPositions() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/podcasts/s1/episodes" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"episode_id":"e1","recording":${recording("r1")}},{"episode_id":"e2","recording":${recording("r2")}},{"episode_id":"e3","recording":${recording("r3")}}],"total":40,"limit":3,"next_cursor":"c2","content_revision":3}"""
                ),
                "POST /api/v1/recordings/progress" to FakeServer.Answer.Json(
                    200,
                    """[{"recording_id":"r2","position_ms":1800000,"speed":1.0,"updated_at":1},{"recording_id":"r3","position_ms":3599000,"speed":1.0,"updated_at":1}]"""
                )
            )
        )
        val page = podcasts(fake).episodes("s1", after = null)
        assertEquals(listOf("r1", "r2", "r3"), page.episodes.map { it.track.id })
        assertEquals(
            listOf(
                Podcasts.State.New("New · 1 h 0 min"),
                Podcasts.State.Remaining("30 min left", 0.5),
                Podcasts.State.Played
            ),
            page.episodes.map { it.state }
        )
        assertEquals("c2", page.next)
        assertEquals(40, page.total)
        assertEquals("r2", page.lead?.track?.id)
        assertEquals("Continue · 30 min left", page.leadLabel)
        assertEquals("limit=50", fake.requests.first().query)
    }

    @Test
    fun withNothingInProgressTheNewestEpisodeLeads() {
        val tracks = listOf("r1", "r2").map {
            Track(
                id = it,
                title = it,
                artist = "Show",
                album = null,
                releaseId = null,
                durationMs = 600_000,
                available = true,
                playsFromServices = false,
                liked = false
            )
        }
        val page = Podcasts.EpisodePage(
            episodes = tracks.map { Podcasts.Episode(track = it, positionMs = 0) },
            next = null,
            total = 2
        )
        assertEquals("r1", page.lead?.track?.id)
        assertEquals("Play latest", page.leadLabel)
        assertEquals(Podcasts.State.New("New · 10 min"), Podcasts.Episode(track = tracks[0], positionMs = 0).state)
    }

    @Test
    fun refreshAndUnsubscribeSendTheirRequestIds() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/podcasts/s1/refresh" to FakeServer.Answer.Json(
                    202,
                    """{"request_id":"r1","subscription_id":"s1","job_id":"j1"}"""
                ),
                "POST /api/v1/podcasts/s1/unsubscribe" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"r2","subscription_id":"s1"}"""
                )
            )
        )
        podcasts(fake).refresh("s1", request = "r1")
        podcasts(fake).unsubscribe("s1", request = "r2")
        assertEquals(
            listOf("r1", "r2"),
            fake.requests.map { it.jsonObject!!["request_id"]?.jsonPrimitive?.content }
        )
    }
}
