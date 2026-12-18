package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistPageTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun recording(id: String): String =
        """{"id":"$id","library_id":"l1","title":"Song $id","inherited_title":"Song","inherited_artist":"Band","artist":"Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":null,"release_id":null}"""

    @Test
    fun theArtistPageHoldsTracksAlbumsAndAppearances() = runTest {
        val release =
            """{"id":"a1","library_id":"l1","title":"Record","artist":"Band","artist_id":"ar1","track_count":9,"duration_ms":1800000,"inferred_artist":null,"year":2001}"""
        val body =
            """{"artist":{"id":"ar1","library_id":"l1","name":"Band","recording_count":12,"release_count":1,"featured_recording_count":2,"member_only":false,"provider_photo":false,"artwork_recording_id":null},"recordings":{"items":[${recording("r1")}],"total":12,"offset":0,"limit":50},"releases":{"items":[$release],"total":1,"offset":0,"limit":50},"featured_recordings":{"items":[${recording("r9")}],"total":2,"offset":0,"limit":50}}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/artists/ar1" to FakeServer.Answer.Json(200, body)))
        val page = ArtistPage(api = HitoAPI(address = address, token = "session-token-1", client = fake.client)).load("ar1")
        assertEquals("Band", page.name)
        assertEquals("12 tracks · 1 album in your library · 2 appearances", page.stats)
        assertEquals(listOf("r1"), page.tracks.map { it.id })
        assertEquals(listOf("Record"), page.albums.map { it.title })
        assertEquals(listOf("r9"), page.appearances.map { it.id })
    }

    @Test
    fun countsReadLikeTheWeb() {
        assertEquals("1 track", ArtistPage.counts(tracks = 1, albums = 0, featured = 0))
        assertEquals("0 tracks", ArtistPage.counts(tracks = 0, albums = 0, featured = 0))
        assertEquals(
            "3 tracks · 2 albums in your library · 1 appearance",
            ArtistPage.counts(tracks = 3, albums = 2, featured = 1)
        )
    }
}
