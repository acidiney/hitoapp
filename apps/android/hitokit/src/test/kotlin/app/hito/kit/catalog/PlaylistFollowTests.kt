package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PlaylistFollowTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun following(fake: FakeServer): PlaylistFollowing =
        PlaylistFollowing(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun status(state: String, interval: String = "daily", review: String = "null"): String =
        """{"playlist_id":"p1","generation":4,"content_revision":9,"interval":"$interval","snapshot":"s","last_refreshed_at":1700000000,"next_refresh_at":1700086400,"status":"$state","error":null,"review":$review}"""

    private fun review(changes: String, resumable: Boolean = true): String =
        """{"connection_name":"Mixes","installation_revision":3,"service_revision":7,"resumable":$resumable,"changes":[$changes]}"""

    @Test
    fun statusReadsTheScheduleAndLabels() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playlists/p1/follow" to FakeServer.Answer.Json(
                    200,
                    status("running", interval = "hourly")
                )
            )
        )
        val follow = following(fake).status("p1")
        assertEquals(PlaylistFollowing.State.RUNNING, follow.state)
        assertEquals("Updating", follow.state.label)
        assertTrue(follow.busy)
        assertEquals("Every hour", follow.intervalLabel)
        assertEquals(Instant.ofEpochSecond(1700000000), follow.lastChecked)
        assertEquals(Instant.ofEpochSecond(1700086400), follow.nextCheck)
        assertEquals(9, follow.contentRevision)
    }

    @Test
    fun refreshSendsOneRequestIdAndReportsABusyPlaylist() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/playlists/p1/follow/refresh" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(202, """{"request_id":"r1","job_id":"j1","playlist_id":"p1"}"""),
                        FakeServer.Answer.Json(409, """{"error":"busy"}""")
                    )
                )
            )
        )
        following(fake).refresh("p1", request = "r1")
        assertEquals("r1", fake.requests.first().jsonObject!!["request_id"]?.jsonPrimitive?.content)
        val thrown = runCatching { following(fake).refresh("p1", request = "r2") }.exceptionOrNull()
        assertEquals(PlaylistFollowing.Problem.Busy, thrown)
    }

    @Test
    fun resumeSendsTheReviewedRevisionsInOneSyncChange() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playlists/p1/follow" to FakeServer.Answer.Json(
                    200,
                    status("paused", review = review("""{"kind":"credential","before":["a"],"after":["b"]}"""))
                ),
                "POST /api/v1/sync" to FakeServer.Answer.Acknowledging
            )
        )
        val follow = following(fake).status("p1")
        following(fake).resume("p1", follow, device = "d1")
        val action = fake.requests.last().jsonObject!!["operations"]!!.jsonArray.first().jsonObject["action"]!!.jsonObject
        assertEquals("playlist_follow_resume", action["kind"]?.jsonPrimitive?.content)
        assertEquals("p1", action["playlist_id"]?.jsonPrimitive?.content)
        assertEquals(4, action["expected_generation"]?.jsonPrimitive?.int)
        assertEquals(3, action["installation_revision"]?.jsonPrimitive?.int)
        assertEquals(7, action["service_revision"]?.jsonPrimitive?.int)
    }

    @Test
    fun reviewSentencesMatchTheWeb() {
        fun sentence(changes: String): String =
            HitoJson.decodeFromString<PlaylistFollowing.Review>(review(changes)).sentence

        assertEquals(
            "The Mixes connection was removed or replaced.",
            sentence("""{"kind":"removed","before":[],"after":[]}""")
        )
        assertEquals(
            "The saved access token for Mixes changed.",
            sentence("""{"kind":"credential","before":[],"after":[]}""")
        )
        assertEquals(
            "The Mixes connection no longer offers playlists.",
            sentence("""{"kind":"capabilities","before":["playlists"],"after":["search"]}""")
        )
        assertEquals(
            "The Mixes connection now also offers song search, lyrics and album covers.",
            sentence("""{"kind":"capabilities","before":["playlists"],"after":["playlists","artwork","lyrics","search"]}""")
        )
        assertEquals(
            "The Mixes connection changed.",
            sentence("""{"kind":"capabilities","before":["playlists","search"],"after":["playlists"]}""")
        )
        assertEquals(
            "The Mixes connection changed.",
            sentence("""{"kind":"removed","before":[],"after":[]},{"kind":"credential","before":[],"after":[]}""")
        )
    }

    @Test
    fun aRemovedConnectionNamesTheServiceToConnectAgain() {
        val removed =
            """{"connection_name":"Mixes","installation_revision":0,"service_revision":0,"resumable":false,"changes":[{"kind":"removed","before":["Connected"],"after":["Removed or replaced"]}],"reconnect_service_id":"s1"}"""
        val parsed = HitoJson.decodeFromString<PlaylistFollowing.Review>(removed)
        assertTrue(parsed.removed)
        assertEquals("s1", parsed.reconnectServiceId)
        assertEquals("Connect Mixes again", parsed.reconnectTitle)
        assertEquals("Connect Mixes again and this playlist resumes updating.", parsed.reconnectNote)

        val changed = HitoJson.decodeFromString<PlaylistFollowing.Review>(review("""{"kind":"credential","before":[],"after":[]}"""))
        assertFalse(changed.removed)
        assertNull(changed.reconnectServiceId)
    }

    @Test
    fun changeValuesReadAsPlainWords() {
        val change = HitoJson.decodeFromString<PlaylistFollowing.Change>(
            """{"kind":"capabilities","before":[],"after":["source_links","search"]}"""
        )
        assertEquals("Abilities", change.label)
        assertEquals("None", PlaylistFollowing.Change.value(change.before))
        assertEquals("search, source links", PlaylistFollowing.Change.value(change.after))
    }
}
