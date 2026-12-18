package app.hito.kit.library

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.Playlist
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSummaryTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun home(fake: FakeServer): HomeFeed =
        HomeFeed(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun album(id: String): String =
        """{"id":"$id","title":"Album $id","artist":"Band","inferred_artist":null,"last_played_at":10,"played":4}"""

    private val body: String
        get() {
            val recording =
                """{"id":"r9","library_id":"l1","title":"Unheard Song","inherited_title":"Unheard Song","inherited_artist":"Band","artist":"Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":null,"release_id":null}"""
            val recent = listOf("a1", "a2", "a3", "a4", "a5").joinToString(",") { album(it) }
            return """{"has_music":true,"liked_count":12,"recent_albums":[$recent],"recently_added":[],"unheard":[{"release_id":"a1","title":"Album a1","artist":"Band","inferred_artist":null,"played":11,"remaining":3,"tracks":[$recording]}]}"""
        }

    @Test
    fun homeFillsSixTilesLikeTheWeb() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/home" to FakeServer.Answer.Json(200, body)))
        val summary = home(fake).load()
        assertNotNull(summary)
        val playlists = listOf(Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL))
        assertEquals(
            listOf("Album a1", "Album a2", "Album a3", "Liked tracks", "Mix", "Album a4"),
            summary!!.tiles(playlists).map { it.title }
        )
    }

    @Test
    fun theUnheardCardSaysWhy() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/home" to FakeServer.Answer.Json(200, body)))
        val card = home(fake).load()?.unheard?.firstOrNull()
        assertNotNull(card)
        assertEquals("3 more tracks from Album a1", card!!.headline)
        assertEquals("You played 11 tracks from this album. These are the ones you haven't heard yet.", card.reason)
        assertEquals(listOf("r9"), card.tracks.map { it.id })
    }

    @Test
    fun withoutTheSummaryTilesStillMixAlbumsLikedAndPlaylists() {
        val albums = listOf("a1", "a2", "a3", "a4").map {
            Album(id = it, title = "Album $it", artist = null, trackCount = 1, year = null, durationMs = null)
        }
        val playlists = listOf(
            Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL),
            Playlist(id = "p2", name = "Leftovers", kind = Playlist.Kind.LOCAL)
        )
        assertEquals(
            listOf("Album a1", "Album a2", "Album a3", "Liked tracks", "Mix", "Leftovers"),
            QuickTile.mixed(albums = albums, playlists = playlists).map { it.title }
        )
        assertEquals(
            listOf("Album a1", "Liked tracks"),
            QuickTile.mixed(albums = albums.take(1), playlists = emptyList()).map { it.title }
        )
    }

    @Test
    fun recentlyPlayedKeepsTheServerOrder() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/home" to FakeServer.Answer.Json(200, body)))
        val summary = home(fake).load()
        assertNotNull(summary)
        assertEquals(listOf("a1", "a2", "a3", "a4", "a5"), summary!!.recentAlbums.map { it.id })
        assertTrue(summary.hasMusic)
    }

    @Test
    fun anAccountWithNoMusicAndNothingToJumpBackToIsEmpty() = runTest {
        val empty = """{"has_music":false,"liked_count":0,"recent_albums":[],"recently_added":[],"unheard":[]}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/home" to FakeServer.Answer.Json(200, empty)))
        val summary = home(fake).load()
        assertNotNull(summary)
        assertTrue(summary!!.isEmpty(playlists = emptyList()))
        assertFalse(summary.isEmpty(playlists = listOf(Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL))))
    }

    @Test
    fun anOlderServerWithoutHomeFallsBack() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/home" to FakeServer.Answer.Json(404, """{"error":"Resource not found"}""")))
        assertNull(home(fake).load())
    }
}
