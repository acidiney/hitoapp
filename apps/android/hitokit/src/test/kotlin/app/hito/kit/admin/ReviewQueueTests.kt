package app.hito.kit.admin

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewQueueTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val base = "/api/v1/artist-matching/review-queue"

    private fun queue(fake: FakeServer): ReviewQueue =
        ReviewQueue(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val page: String =
        """{"items":[{"artist_id":"c1","name":"Fixture Band","undecided_tracks":3,"needs_search":false,"search_recording_id":null,"candidates":[{"provider_artist_id":"m1","name":"Fixture Band","disambiguation":"UK rock band","kind":"Group","country":"GB","corroborated_titles":2,"in_library":false,"origin":"name_search"},{"provider_artist_id":"m2","name":"Fixture Band","disambiguation":null,"kind":null,"country":null,"corroborated_titles":1,"in_library":true,"origin":"matched_on_other_tracks"}]},{"artist_id":"c2","name":"Unknown Duo","undecided_tracks":1,"needs_search":true,"search_recording_id":"r7","candidates":[]}],"total":51,"offset":0,"limit":50}"""

    @Test
    fun theQueueListsCreditsWithTheirCandidates() = runTest {
        val fake = FakeServer(routes = mapOf("GET $base" to FakeServer.Answer.Json(200, page)))
        val read = queue(fake).waiting(offset = 0)
        assertEquals(51, read.total)
        assertEquals(listOf("Fixture Band", "Unknown Duo"), read.items.map { it.name })
        assertEquals("3 tracks", read.items[0].tracks)
        assertTrue(read.items[1].needsSearch)
        assertEquals("r7", read.items[1].searchRecordingId)
        assertEquals("limit=50&offset=0", fake.requests.last().query)
    }

    @Test
    fun candidatesDescribeThemselvesLikeTheWeb() = runTest {
        val fake = FakeServer(routes = mapOf("GET $base" to FakeServer.Answer.Json(200, page)))
        val candidates = queue(fake).waiting(offset = 0).items[0].candidates
        assertEquals(
            "UK rock band · Group · United Kingdom · 2 titles match your library",
            candidates[0].details
        )
        assertEquals("Fixture Band, UK rock band", candidates[0].label)
        assertEquals(
            "Matched on 1 other track of this credit · already in your artists",
            candidates[1].details
        )
    }

    @Test
    fun dismissedSuggestionsArePagedSeparately() = runTest {
        val fake = FakeServer(routes = mapOf("GET $base/dismissed" to FakeServer.Answer.Json(200, page)))
        queue(fake).dismissed(offset = 50)
        assertEquals("limit=50&offset=50", fake.requests.last().query)
    }

    @Test
    fun confirmingFollowsTheServerUntilEveryTrackIsApplied() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST $base/c1/confirm" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(
                            200,
                            """{"request_id":"00000000-0000-0000-0000-000000000001","artist_id":"c1","provider_artist_id":"m1","applied":500,"kept":0,"remaining":10,"next_after":"cursor-1"}"""
                        ),
                        FakeServer.Answer.Json(
                            200,
                            """{"request_id":"00000000-0000-0000-0000-000000000002","artist_id":"c1","provider_artist_id":"m1","applied":10,"kept":0,"remaining":0,"next_after":null}"""
                        )
                    )
                )
            )
        )
        queue(fake).confirm(credit = "c1", artist = "m1")
        val bodies = fake.requests.mapNotNull { it.jsonObject }
        assertEquals(2, bodies.size)
        assertEquals(listOf("m1", "m1"), bodies.map { it["provider_artist_id"]?.jsonPrimitive?.content })
        assertTrue(bodies[0]["after"] == null || bodies[0]["after"] is JsonNull)
        assertEquals("cursor-1", bodies[1]["after"]?.jsonPrimitive?.content)
        assertNotEquals(
            bodies[0]["request_id"]?.jsonPrimitive?.content,
            bodies[1]["request_id"]?.jsonPrimitive?.content
        )
    }

    @Test
    fun dismissingAndRestoringNameTheCandidateOrTheWholeCredit() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST $base/c1/dismiss" to FakeServer.Answer.Acknowledging,
                "POST $base/c1/restore" to FakeServer.Answer.Acknowledging
            )
        )
        queue(fake).dismiss(credit = "c1", artist = null)
        assertTrue(fake.requests.last().jsonObject?.isEmpty() == true)
        queue(fake).restore(credit = "c1", artist = "m2")
        assertEquals("m2", fake.requests.last().jsonObject?.get("provider_artist_id")?.jsonPrimitive?.content)
    }
}
