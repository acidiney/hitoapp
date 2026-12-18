package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackMetadataTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun metadata(fake: FakeServer): TrackMetadata =
        TrackMetadata(api = HitoAPI(address = address, token = "session-token-1", client = fake.client), device = "device-1")

    private val body =
        """{"recording_id":"r1","title":{"value":"My Song","inherited":"Song","personal":"My Song","operation_id":"o1"},"artist":{"value":"Band","inherited":"Band","personal":null,"operation_id":null},"musicbrainz_recording_id":"mb-1","release_facts":{"year":1999,"track_total":12,"label":"Label"},"audio_format":{"format":"flac","bit_depth":16,"sample_rate_hz":44100,"size_bytes":20000000},"last_played":null,"appears_in":[],"credited_artists":[],"observations":{"items":[],"next_cursor":null},"selected_observation":{"album":"Record","duration_ms":200000}}"""

    @Test
    fun detailsSayWhichValuesAreYours() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/recordings/r1/metadata" to FakeServer.Answer.Json(200, body)))
        val loaded = metadata(fake).load("r1")
        assertEquals(TrackMetadata.Value(value = "My Song", source = "Song", personal = "My Song"), loaded.title)
        assertEquals("Personal title · Source title: Song", loaded.title.note(field = "title"))
        assertEquals("Following source metadata · Source artist: Band", loaded.artist.note(field = "artist"))
        assertEquals(listOf("Record", "1999", "Label", "FLAC · 16-bit · 44.1 kHz"), loaded.facts)
        assertEquals("mb-1", loaded.musicBrainz)
    }

    @Test
    fun savingAPersonalValueAndGoingBackAreSyncChanges() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        metadata(fake).save("r1", field = TrackMetadata.Field.TITLE, personal = "Mine")
        metadata(fake).save("r1", field = TrackMetadata.Field.ARTIST, personal = null)
        val actions = fake.requests.map { req ->
            val obj = req.jsonObject!!["operations"]!!.jsonArray.first().jsonObject["action"]!!.jsonObject
            obj.mapValues { it.value.jsonPrimitive.content }
        }
        assertEquals(
            listOf(
                mapOf("kind" to "recording_title_set", "recording_id" to "r1", "title" to "Mine"),
                mapOf("kind" to "recording_artist_inherit", "recording_id" to "r1")
            ),
            actions
        )
        assertEquals("device-1", fake.requests.first().jsonObject!!["device_id"]?.jsonPrimitive?.content)
    }
}
