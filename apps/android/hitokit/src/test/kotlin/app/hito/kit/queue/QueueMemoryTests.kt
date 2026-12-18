package app.hito.kit.queue

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import app.hito.kit.playback.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueMemoryTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private fun track(id: String, ms: Int = 200_000): Track = Track(
        id = id,
        title = "Song $id",
        artist = "Band",
        album = null,
        releaseId = null,
        durationMs = ms,
        available = true,
        playsFromServices = false,
        liked = false
    )

    private fun memory(): QueueMemory =
        QueueMemory(store = InMemoryKeyValueStore(), account = "account-1")

    @Test
    fun aSavedQueueComesBackWithItsTrackAndPosition() {
        val memory = memory()
        memory.save(ids = listOf("a", "b", "c"), index = 1, position = 42.5, context = "Fixture Album")
        assertEquals(
            StoredQueue(ids = listOf("a", "b", "c"), index = 1, position = 42.5, context = "Fixture Album"),
            memory.load()
        )
        memory.forget()
        assertNull(memory.load())
    }

    @Test
    fun eachAccountKeepsItsOwnQueue() {
        val store = InMemoryKeyValueStore()
        QueueMemory(store = store, account = "account-1").save(
            ids = listOf("a"),
            index = 0,
            position = 1.0,
            context = "Mine"
        )
        assertNull(QueueMemory(store = store, account = "account-2").load())
    }

    @Test
    fun aLongQueueKeepsFiftyBehindAndFiveHundredInAll() {
        val ids = (0 until 900).map { "r$it" }
        val memory = memory()
        memory.save(ids = ids, index = 300, position = 0.0, context = "Long")
        val stored = memory.load()!!
        assertEquals("r250", stored.ids.first())
        assertEquals(500, stored.ids.size)
        assertEquals("r300", stored.ids[stored.index])
    }

    @Test
    fun tracksThatAreGoneAreLeftOutAndThePlaceIsKept() {
        val stored = StoredQueue(ids = listOf("a", "b", "c", "d"), index = 2, position = 30.0, context = "Mix")
        val kept = stored.restore(listOf(track("a"), track("c"), track("d")))!!
        assertEquals(listOf("a", "c", "d"), kept.tracks.map { it.id })
        assertEquals(1, kept.index)
        assertEquals(30.0, kept.position, 0.0)
        val gone = stored.restore(listOf(track("a"), track("b"), track("d")))!!
        assertEquals("d", gone.tracks[gone.index].id)
        assertEquals(0.0, gone.position, 0.0)
        assertNull(stored.restore(emptyList()))
        val short = StoredQueue(ids = listOf("a"), index = 0, position = 500.0, context = "Mix")
            .restore(listOf(track("a", ms = 90_000)))!!
        assertEquals(90.0, short.position, 0.0)
    }

    @Test
    fun recordingsAreLookedUpTogether() = runTest {
        val recording =
            """{"id":"r1","library_id":"l1","title":"Song","inherited_title":"Song","inherited_artist":"Band","artist":"Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":null,"release_id":null}"""
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/recordings/lookup" to FakeServer.Answer.Json(200, "[$recording]"))
        )
        val library = Library(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))
        assertEquals(listOf("r1"), library.lookup(listOf("r1", "r2")).map { it.id })
        assertEquals(
            listOf("r1", "r2"),
            fake.requests.first().jsonObject?.get("recording_ids")?.jsonArray?.map { it.jsonPrimitive.content }
        )
    }
}
