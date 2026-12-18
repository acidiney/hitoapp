package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MetadataHistoryTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun history(fake: FakeServer): MetadataHistory =
        MetadataHistory(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val file =
        """{"id":"o1","source_id":null,"release_id":null,"provider":"local","origin":"file_inspection","observed_at":1700000000,"inspection_version":1,"plugin_installation_id":null,"provider_recording_id":null,"provider_revision":null,"title":"Owned title","artist":"Owned artist","album":null,"album_artist":null,"duration_ms":1000,"disc_number":null,"track_number":null,"tags":{"title":{"value":"Owned title","location":{"kind":"format"}},"artist":{"value":"Owned artist","location":{"kind":"audio_stream","index":0}},"album":null,"album_artist":null,"disc":null,"track":null,"track_total":null,"audio":{"format":"WAV","bit_depth":16,"sample_rate_hz":16000},"genre":{"value":"Owned genre","location":{"kind":"format"}},"musicbrainz_artist_tags":[]}}"""
    private val provider =
        """{"id":"o2","source_id":null,"release_id":null,"provider":"Owned fake","origin":"provider_response","observed_at":null,"inspection_version":1,"plugin_installation_id":"i1","provider_recording_id":"p-9","provider_revision":"r3","title":"Owned title","artist":"Owned artist","album":"Owned album","album_artist":null,"duration_ms":1000,"disc_number":null,"track_number":null,"tags":null}"""

    @Test
    fun observationsReadLikeTheWeb() = runTest {
        val body =
            """{"recording_id":"t1","title":{"value":"Owned title"},"artist":{"value":"Owned artist"},"selected_observation":$provider,"observations":{"items":[$file,$provider],"next_before":1699999000}}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/recordings/t1/metadata" to FakeServer.Answer.Json(200, body)))
        val page = history(fake).page("t1", before = null)
        assertEquals(listOf("o1", "o2"), page.observations.map { it.id })
        assertEquals("o2", page.selected)
        assertEquals(1699999000, page.next)

        val local = page.observations[0]
        assertEquals("Metadata read from local file", local.heading)
        assertEquals("Owned title · Owned artist · Unknown album", local.summary)
        assertEquals(Instant.ofEpochSecond(1700000000), local.whenAt)
        assertEquals(listOf("Title", "Artist", "Album", "Album artist", "Disc", "Track"), local.tags.map { it.label })
        assertEquals(listOf("Owned title", "Owned artist", null, null, null, null), local.tags.map { it.value })
        assertEquals(listOf("File tags", "Audio stream 1", null, null, null, null), local.tags.map { it.place })

        val remote = page.observations[1]
        assertEquals("Metadata read from Owned fake", remote.heading)
        assertNull(remote.whenAt)
        assertEquals(MetadataHistory.Origin.Provider(recording = "p-9", revision = "r3"), remote.origin)
    }

    @Test
    fun olderObservationsAskForTheCursor() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/t1/metadata" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"t1","selected_observation":null,"observations":{"items":[],"next_before":null}}"""
                )
            )
        )
        val page = history(fake).page("t1", before = 1699999000)
        assertTrue(page.observations.isEmpty())
        assertNull(page.next)
        assertEquals("before=1699999000", fake.requests.first().query)
    }
}
