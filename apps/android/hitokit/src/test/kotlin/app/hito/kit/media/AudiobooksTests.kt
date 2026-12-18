package app.hito.kit.media

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudiobooksTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun audiobooks(fake: FakeServer): Audiobooks =
        Audiobooks(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun chapter(entry: String, recording: String, duration: Int): String =
        """{"entry_id":"$entry","position":0,"recording_id":"$recording","title":"Chapter $entry","inherited_title":"Chapter $entry","artist":"Author","inherited_artist":"Author","album":null,"release_id":null,"duration_ms":$duration,"available":true,"plays_from_services":false,"liked":false}"""

    @Test
    fun booksArePaged() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/audiobooks/page" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"id":"b1","name":"Fixture Book","kind":"local"}],"pagination":{"limit":24,"next_cursor":"n2","previous_cursor":null}}"""
                )
            )
        )
        val page = audiobooks(fake).books(cursor = null)
        assertEquals(listOf("Fixture Book"), page.books.map { it.name })
        assertEquals("n2", page.next)
        assertEquals("limit=24", fake.requests.first().query)
    }

    @Test
    fun aBookContinuesWhereYouStopped() = runTest {
        val body =
            """{"playlist":{"id":"b1","name":"Fixture Book","kind":"local"},"chapters":[${chapter("e1", "r1", duration = 600_000)},${chapter("e2", "r2", duration = 600_000)}],"bookmarks":[{"id":"k1","audiobook_id":"b1","entry_id":"e2","recording_id":"r2","position_ms":90000,"label":"Good part"}],"continuation":{"chapter":{"audiobook_id":"b1","entry_id":"e2","recording_id":"r2"},"progress":{"recording_id":"r2","position_ms":300000,"speed":1.0,"updated_at":1}}}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/audiobooks/b1" to FakeServer.Answer.Json(200, body)))
        val book = audiobooks(fake).detail("b1")
        assertEquals(listOf("r1", "r2"), book.chapters.map { it.track.id })
        assertEquals(Audiobooks.Continuation(index = 1, positionMs = 300_000), book.continuation)
        assertEquals("Continue ch. 2 · 5:00", book.continueLabel)
        assertEquals(Audiobooks.Overall(fraction = 0.75, left = "5 min left"), book.overall)
        assertEquals(listOf("Good part"), book.bookmarks.map { it.label })
        assertEquals(1, book.bookmarks.first().chapterIndex)
        assertEquals(listOf("e1", "e2"), book.anchors.map { it.entryId })
    }

    @Test
    fun aBookNotStartedHasNoContinuation() = runTest {
        val body =
            """{"playlist":{"id":"b1","name":"Fixture Book","kind":"local"},"chapters":[${chapter("e1", "r1", duration = 0)}],"bookmarks":[],"continuation":null}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/audiobooks/b1" to FakeServer.Answer.Json(200, body)))
        val book = audiobooks(fake).detail("b1")
        assertNull(book.continuation)
        assertNull(book.continueLabel)
        assertNull(book.overall)
    }

    @Test
    fun creatingAndBookmarkingAreSyncChanges() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        val books = audiobooks(fake)
        books.create(from = "p1", device = "d1")
        val anchor = AudiobookAnchor(audiobookId = "b1", entryId = "e2", recordingId = "r2")
        val bookmark = books.bookmark(anchor, at = 90_000, label = "Good part", device = "d1")
        books.removeBookmark(bookmark, from = "b1", device = "d1")
        val actions = fake.requests.map { it.jsonObject!!["operations"]!!.jsonArray.first().jsonObject["action"]!!.jsonObject }
        assertEquals(
            listOf("audiobook_create", "audiobook_bookmark_create", "audiobook_bookmark_remove"),
            actions.map { it["kind"]?.jsonPrimitive?.content }
        )
        assertEquals("p1", actions[0]["playlist_id"]?.jsonPrimitive?.content)
        assertEquals(90_000, actions[1]["position_ms"]?.jsonPrimitive?.int)
        assertEquals("Good part", actions[1]["label"]?.jsonPrimitive?.content)
        assertEquals(bookmark, actions[1]["bookmark_id"]?.jsonPrimitive?.content)
        assertEquals(bookmark, actions[2]["bookmark_id"]?.jsonPrimitive?.content)
    }
}
