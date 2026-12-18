package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistReviewTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val context =
        """{"account_id":"u1","recording_id":"r1","library_id":"l1","artist_id":"ar1","credited_name":"Band","source_id":null,"observation_id":"o1","artist_operation_id":null,"access_grant_id":"g1","metadata_binding":{"id":"b1","revision":2},"provider":{"kind":"http_plugin","installation_id":"i1"},"policy_revision":7,"connection":{"installation_revision":3,"service_id":"s1","service_revision":1}}"""

    private fun review(fake: FakeServer): ArtistReview =
        ArtistReview(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun providersAreNamedTheWayTheListenerKnowsThem() = runTest {
        val on = FakeServer(
            routes = mapOf(
                "GET /api/v1/metadata/settings" to FakeServer.Answer.Json(
                    200,
                    """{"revision":4,"enabled":true,"providers":[{"kind":"builtin_musicbrainz"},{"kind":"http_plugin","installation_id":"i1"}],"automatic_artist_lookup":true,"automatic_artwork":true,"automatic_service_search":true}"""
                )
            )
        )
        val providers = review(on).providers(named = mapOf("i1" to "Owned fake"))
        assertEquals(listOf("MusicBrainz", "Owned fake"), providers.map { it.name })

        val off = FakeServer(
            routes = mapOf(
                "GET /api/v1/metadata/settings" to FakeServer.Answer.Json(
                    200,
                    """{"revision":4,"enabled":false,"providers":[{"kind":"builtin_musicbrainz"}],"automatic_artist_lookup":true,"automatic_artwork":true,"automatic_service_search":true}"""
                )
            )
        )
        assertTrue(review(off).providers(named = emptyMap()).isEmpty())
    }

    @Test
    fun aSearchSendsTheReviewContextBackUnchanged() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/metadata/settings" to FakeServer.Answer.Json(
                    200,
                    """{"revision":4,"enabled":true,"providers":[{"kind":"http_plugin","installation_id":"i1"}],"automatic_artist_lookup":true,"automatic_artwork":true,"automatic_service_search":true}"""
                ),
                "POST /api/v1/recordings/r1/artist-review/context" to FakeServer.Answer.Json(200, context),
                "POST /api/v1/recordings/r1/artist-review/search" to FakeServer.Answer.Json(
                    200,
                    """{"status":"available","context":$context,"page":{"query":"Band","snapshot":null,"items":[{"artist":{"id":"p1","name":"Band"},"kind":"group","disambiguation":"from Luanda","country":"AO","begin_year":1999},{"artist":{"id":"p2","name":"Band Two"},"kind":null,"disambiguation":null}],"total_count":2,"next_cursor":null}}"""
                )
            )
        )
        val provider = review(fake).providers(named = mapOf("i1" to "Owned fake")).first()
        val started = review(fake).start(recording = "r1", provider = provider)
        val providerSent = fake.requests[1].jsonObject!!["provider"]!!.jsonObject
        assertEquals("http_plugin", providerSent["kind"]?.jsonPrimitive?.content)
        assertEquals("i1", providerSent["installation_id"]?.jsonPrimitive?.content)

        val (session, found) = review(fake).search(" Band ", inSession = started)
        assertEquals(
            listOf(
                ArtistCandidate(id = "p1", name = "Band", detail = "Group · from Luanda · AO · 1999"),
                ArtistCandidate(id = "p2", name = "Band Two", detail = null)
            ),
            found
        )
        assertEquals(started, session)
        val body = fake.requests.last().jsonObject!!
        assertEquals(HitoJson.parseToJsonElement(context), body["context"])
        val searchObj = body["search"]!!.jsonObject
        assertEquals("Band", searchObj["query"]?.jsonPrimitive?.content)
        assertEquals(20, searchObj["limit"]?.jsonPrimitive?.int)
    }

    @Test
    fun aChosenArtistIsPreviewedThenConfirmed() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-review/preview" to FakeServer.Answer.Json(
                    200,
                    """{"status":"available","context":$context,"profile":{"artist":{"id":"p1","name":"Band"},"sort_name":"Band, The","kind":"group","disambiguation":null,"revision":null}}"""
                ),
                "POST /api/v1/recordings/r1/artist-review/confirm" to FakeServer.Answer.Json(200, """{"id":"as1"}""")
            )
        )
        val session = ArtistReview.Session(recording = "r1", context = HitoJson.parseToJsonElement(context))
        val candidate = ArtistCandidate(id = "p1", name = "Band", detail = null)
        val (next, profile) = review(fake).preview(candidate, inSession = session)
        assertEquals(ArtistProfile(name = "Band", detail = "Group"), profile)
        review(fake).confirm(candidate, inSession = next)
        val body = fake.requests.last().jsonObject!!
        assertEquals("p1", body["provider_artist_id"]?.jsonPrimitive?.content)
        assertEquals(7, body["context"]!!.jsonObject["policy_revision"]?.jsonPrimitive?.int)
    }

    @Test
    fun aReviewThatCantGoOnSaysWhy() = runTest {
        val session = ArtistReview.Session(recording = "r1", context = JsonObject(emptyMap()))
        val off = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-review/search" to FakeServer.Answer.Json(
                    200,
                    """{"status":"disabled"}"""
                )
            )
        )
        val offError = runCatching { review(off).search("Band", inSession = session) }.exceptionOrNull()
        assertEquals(ArtistReview.Problem("Track details from plugins are off in your settings."), offError)

        val changed = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-review/confirm" to FakeServer.Answer.Json(
                    409,
                    """{"error":"changed"}"""
                )
            )
        )
        val changedError = runCatching {
            review(changed).confirm(ArtistCandidate(id = "p1", name = "Band", detail = null), inSession = session)
        }.exceptionOrNull()
        assertEquals(ArtistReview.Problem("This track changed while you were choosing. Start again."), changedError)
    }
}
