package app.hito.kit.copies

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.TrackMetadata
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingCopiesTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun copies(fake: FakeServer): RecordingCopies =
        RecordingCopies(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun copiesSayHowHitoKnowsTheyMatch() = runTest {
        val body =
            """{"canonical_id":"r1","copies":[{"recording_id":"r1","title":"Song","artist":"Band","album":"Record","available":true,"canonical":true,"proof":null,"sources":[{"id":"s1","recording_id":"r1","provider":"local","label":"Song.flac","ready":true,"can_prepare":false}]},{"recording_id":"r2","title":"Song","artist":"Band","album":null,"available":false,"canonical":false,"proof":"isrc","sources":[]}]}"""
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/copies" to FakeServer.Answer.Json(200, body))
        )
        val found = copies(fake).load("r1")
        assertEquals(listOf("r1", "r2"), found.map { it.id })
        assertEquals(listOf("Band · Record", "Band"), found.map { it.line })
        assertEquals(listOf("Audio ready", "No audio ready"), found.map { it.audio })
        assertEquals(listOf("Shown in your lists", "Same ISRC"), found.map { it.proof })
        assertEquals(listOf(false, true), found.map { it.canSeparate })
        assertEquals(listOf("Song.flac · ready"), found.first().sources)
    }

    @Test
    fun separatingACopyAsksTheServer() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r2/copies/split" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r2","separate":true}"""
                )
            )
        )
        assertTrue(copies(fake).separate("r2"))
    }

    @Test
    fun creditsJoinLikeTheWeb() {
        val credits = listOf(
            TrackMetadata.Credit(name = "A", join = " feat. "),
            TrackMetadata.Credit(name = "B", join = null),
            TrackMetadata.Credit(name = "C", join = null)
        )
        assertEquals("A feat. B, C", TrackMetadata.creditLine(credits))
        assertNull(TrackMetadata.creditLine(emptyList()))
    }
}
