package app.hito.kit.lyrics

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.playback.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricChoicesTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun choices(fake: FakeServer): LyricChoices =
        LyricChoices(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val identities =
        """{"recording_id":"r1","items":[{"installation_id":"p1","installation_revision":2,"label":"Lyrics Co","provider_recording":{"id":"t1"},"selectable":true,"selector":{"kind":"identity","identity_id":"i1","identity_revision":3}},{"installation_id":"p2","installation_revision":1,"label":"Tags","provider_recording":{"id":"t2"},"selectable":true,"selector":{"kind":"observation","observation_id":"o1"}}]}"""

    @Test
    fun choicesSayWhereTheyCameFrom() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/recordings/r1/lyrics/identities" to FakeServer.Answer.Json(200, identities)))
        val found = choices(fake).identities("r1")
        assertEquals(listOf("Lyrics Co", "Tags"), found.map { it.label })
        assertEquals(listOf("Chosen by you", "From this track's details"), found.map { it.origin })
        assertEquals(listOf(true, false), found.map { it.removable })
    }

    @Test
    fun readingAChoiceSendsItsSelector() = runTest {
        val ready =
            """{"status":"ready_v2","recording_id":"r1","document_digest":"d","provider_recording":{"id":"t1"},"selector":{"kind":"identity","identity_id":"i1","identity_revision":3},"document":{"recording":{"id":"t1"},"lyrics":{"id":"l","rendition_id":"x","content":{"kind":"anchored","lines":[{"start_ms":1000,"text":"One"},{"start_ms":4000,"text":"Two"}]}}}}"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/identities" to FakeServer.Answer.Json(200, identities),
                "POST /api/v1/recordings/r1/lyrics/identities/read" to FakeServer.Answer.Json(200, ready)
            )
        )
        val first = choices(fake).identities("r1").first()
        val result = choices(fake).read("r1", first)
        assertEquals(
            LyricsResult.Lines(
                listOf(
                    LyricLine(start = 1.0, end = 4.0, text = "One"),
                    LyricLine(start = 4.0, end = Double.POSITIVE_INFINITY, text = "Two")
                ),
                from = "Lyrics Co"
            ),
            result
        )
        val body = fake.requests.last().jsonObject!!
        assertEquals(2, body["installation_revision"]?.jsonPrimitive?.int)
        assertEquals("i1", body["selector"]!!.jsonObject["identity_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun plainLyricsHaveNoTiming() {
        val lines = LyricChoices.lines(plain = listOf("a", "b"))
        assertTrue(lines.all { it.start < 0 })
        assertEquals(listOf("a", "b"), lines.map { it.text })
    }

    @Test
    fun aMatchIsReviewedThenKept() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/services" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","items":[{"installation_id":"p1","installation_revision":2,"label":"Lyrics Co"}]}"""
                ),
                "POST /api/v1/recordings/r1/lyrics/candidates" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"id":"t9","title":"Song","artist":"Band","duration_ms":200000,"release":{"id":"a","title":"Record","artist":"Band"}}],"next_cursor":null}"""
                ),
                "POST /api/v1/recordings/r1/lyrics/identities/review" to FakeServer.Answer.Json(
                    200,
                    """{"review_stamp":"s1","candidate":{"id":"t9","title":"Song","artist":"Band","duration_ms":200000,"release":null}}"""
                ),
                "POST /api/v1/recordings/r1/lyrics/identities" to FakeServer.Answer.Json(
                    200,
                    """{"installation_id":"p1","installation_revision":2,"label":"Lyrics Co","provider_recording":{"id":"t9"},"selectable":true,"selector":{"kind":"identity","identity_id":"i9","identity_revision":1}}"""
                )
            )
        )
        val service = choices(fake).services("r1").first()
        val hits = choices(fake).search("r1", service, query = "Song Band")
        assertEquals(listOf("Song"), hits.map { it.title })
        val review = choices(fake).review("r1", service, hits[0])
        assertEquals("s1", review.stamp)
        val kept = choices(fake).keep("r1", service, hits[0], stamp = review.stamp)
        assertEquals("Chosen by you", kept.origin)
        val keep = fake.requests.last().jsonObject!!
        assertEquals("s1", keep["review_stamp"]?.jsonPrimitive?.content)
        assertEquals("t9", keep["candidate"]!!.jsonObject["provider_recording_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun aChoiceCanBeRemoved() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "DELETE /api/v1/recordings/r1/lyrics/identities/i1" to FakeServer.Answer.Text(204, "")
            )
        )
        choices(fake).remove("r1", identity = "i1")
        assertEquals("DELETE /api/v1/recordings/r1/lyrics/identities/i1", fake.requests.first().line)
    }

    @Test
    fun automaticLyricsComeFromTheFirstService() = runTest {
        val ready =
            """{"status":"ready_v1","recording_id":"r1","installation_id":"p1","installation_revision":2,"label":"Lyrics Co","document_digest":"d","provider_recording":{"id":"t"},"document":{"recording":{"id":"t"},"lyrics":{"id":"l","rendition_id":"x","lines":[{"start_ms":0,"end_ms":2000,"text":"Hi"}]}}}"""
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/recordings/r1/lyrics/automatic" to FakeServer.Answer.Json(200, ready))
        )
        assertEquals(
            LyricsResult.Lines(listOf(LyricLine(start = 0.0, end = 2.0, text = "Hi")), from = "Lyrics Co"),
            choices(fake).automatic("r1")
        )
        val none = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/lyrics/automatic" to FakeServer.Answer.Json(200, """{"status":"not_found"}""")
            )
        )
        assertEquals(LyricsResult.None, choices(none).automatic("r1"))
    }

    @Test
    fun theAutomaticSwitchIsOnUntilTurnedOffPerAccount() {
        val store = InMemoryKeyValueStore()
        assertTrue(LyricChoices.automaticEnabled(store = store, account = "a1"))
        LyricChoices.setAutomatic(false, store = store, account = "a1")
        assertFalse(LyricChoices.automaticEnabled(store = store, account = "a1"))
        assertTrue(LyricChoices.automaticEnabled(store = store, account = "a2"))
    }

    @Test
    fun accountDeletionRemovesTheLocalLyricsPreference() {
        val store = InMemoryKeyValueStore()
        LyricChoices.setAutomatic(false, store = store, account = "a1")
        LyricChoices.clearAccountPreferences(store = store, account = "a1")
        assertTrue(LyricChoices.automaticEnabled(store = store, account = "a1"))
    }

    @Test
    fun yourChoiceComesFirstThenAutomaticLyrics() = runTest {
        val ready = """{"status":"ready_v2","document":{"lyrics":{"id":"l","rendition_id":"x","content":{"kind":"plain","lines":["Mine"]}}}}"""
        val chosen = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/identities" to FakeServer.Answer.Json(200, identities),
                "POST /api/v1/recordings/r1/lyrics/identities/read" to FakeServer.Answer.Json(200, ready)
            )
        )
        assertEquals(
            LyricsResult.Lines(LyricChoices.lines(plain = listOf("Mine")), from = "Lyrics Co"),
            choices(chosen).best("r1", automatic = true)
        )
        val auto = """{"status":"ready_v2","label":"Auto Co","document":{"lyrics":{"id":"l","rendition_id":"x","content":{"kind":"plain","lines":["Auto"]}}}}"""
        val nothing = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/lyrics/identities" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","items":[]}"""
                ),
                "POST /api/v1/recordings/r1/lyrics/automatic" to FakeServer.Answer.Json(200, auto)
            )
        )
        assertEquals(
            LyricsResult.Lines(LyricChoices.lines(plain = listOf("Auto")), from = "Auto Co"),
            choices(nothing).best("r1", automatic = true)
        )
        assertEquals(LyricsResult.None, choices(nothing).best("r1", automatic = false))
    }
}
