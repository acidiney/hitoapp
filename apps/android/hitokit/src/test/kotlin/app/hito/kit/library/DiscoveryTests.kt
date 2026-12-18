package app.hito.kit.library

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class DiscoveryTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val groupsJson =
        """{"items":[{"id":"g1","provider":"musicbrainz","provider_artist_id":"m1","name":{"value":"Fixture Band","recording_id":"r1","artist_id":"a1","association_id":"x1"},"library_count":1,"recording_count":3,"release_count":1},{"id":"g2","provider":"musicbrainz","provider_artist_id":"m2","name":{"value":"Other Band","recording_id":"r2","artist_id":"a2","association_id":"x2"},"library_count":1,"recording_count":9,"release_count":2}],"total":2,"offset":0,"limit":24}"""
    private val recordingJson =
        """{"id":"r1","library_id":"l1","title":"Fixture Song","inherited_title":"Fixture Song","inherited_artist":"Fixture Band","artist":"Fixture Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":null,"release_id":null}"""

    private fun discovery(fake: FakeServer): Discovery =
        Discovery(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun radioArtistsAreListedWithTheArtistYouOwnMostFirst() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/artist-identity-groups" to FakeServer.Answer.Json(200, groupsJson)))
        val artists = discovery(fake).artists()
        assertEquals(listOf("Other Band", "Fixture Band"), artists.items.map { it.name })
        assertEquals(listOf(9, 3), artists.items.map { it.tracks })
        assertEquals(
            listOf(
                listOf("api", "v1", "recordings", "r2", "artwork"),
                listOf("api", "v1", "recordings", "r1", "artwork")
            ),
            artists.items.map { it.artworkPath }
        )
        assertEquals("Radio · because you own the most of this artist", artists.heroLabel)
    }

    @Test
    fun aPartialListDoesNotClaimTheArtistYouOwnMost() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/artist-identity-groups" to FakeServer.Answer.Json(
                    200,
                    groupsJson.replace(""""total":2""", """"total":40""")
                )
            )
        )
        val artists = discovery(fake).artists()
        assertEquals("Radio · from an artist in your library", artists.heroLabel)
    }

    @Test
    fun aRadioStartsFromAnArtistAndNamesHowFarItReaches() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/artist-identity-groups/g1/radio" to FakeServer.Answer.Json(
                    200,
                    """{"artist":"Fixture Band","similar_artists":4,"tracks":[$recordingJson]}"""
                )
            )
        )
        val radio = discovery(fake).radio("g1")
        assertEquals(listOf("r1"), radio.tracks.map { it.id })
        assertEquals("Starts with 1 ready track, then 4 nearby artists in your library.", radio.reach)
        assertEquals("Playing a mix of Fixture Band and 4 similar artists from your library.", radio.playing)
    }

    @Test
    fun radioNoticesMatchTheWeb() {
        val one = ArtistRadio(artist = "Fixture Band", similar = 1, tracks = emptyList())
        assertEquals("Playing a mix of Fixture Band and 1 similar artist from your library.", one.playing)
        assertEquals(
            "Playing a mix of Fixture Band from your library.",
            ArtistRadio(artist = "Fixture Band", similar = 0, tracks = emptyList()).playing
        )
        assertEquals(
            "Nothing playable from Fixture Band is in your library right now.",
            ArtistRadio.nothingPlayable("Fixture Band")
        )
    }

    @Test
    fun aRadioWithNoNearbyArtistsStaysWithTheArtist() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/artist-identity-groups/g1/radio" to FakeServer.Answer.Json(
                    200,
                    """{"artist":"Fixture Band","similar_artists":0,"tracks":[$recordingJson]}"""
                )
            )
        )
        assertEquals("Starts with 1 ready track of Fixture Band.", discovery(fake).radio("g1").reach)
    }

    @Test
    fun theFeaturedShelfListsWhatAPluginChose() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/discover/featured" to FakeServer.Answer.Json(
                    200,
                    """{"status":"available","items":[{"installation_id":"i1","installation_revision":2,"provider":"YouTube","id":"f1","title":"Owned Mix","subtitle":"Owned Band","kind":"playlist","reference":"ref-1","item_count":12,"existing_playlist_id":null}]}"""
                )
            )
        )
        val shelf = discovery(fake).featured()
        assertEquals(
            FeaturedShelf.Available(
                listOf(
                    FeaturedItem(
                        id = "f1",
                        title = "Owned Mix",
                        detail = "Owned Band · YouTube",
                        installation = "i1",
                        revision = 2,
                        reference = "ref-1",
                        playlist = null
                    )
                )
            ),
            shelf
        )
    }

    @Test
    fun aShelfThatIsOffSaysWhy() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/discover/featured" to FakeServer.Answer.Json(200, """{"status":"unsupported"}"""))
        )
        assertEquals(FeaturedShelf.Off, discovery(fake).featured())
    }

    @Test
    fun openingAFeaturedItemReusesItsPlaylistOrOpensOne() = runTest {
        val request = UUID.fromString("11111111-2222-4333-8444-555555555555")
        val item = FeaturedItem(
            id = "f1",
            title = "Owned Mix",
            detail = "",
            installation = "i1",
            revision = 2,
            reference = "ref-1",
            playlist = null
        )
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/playlists/open" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"11111111-2222-4333-8444-555555555555","playlist_id":"p7","reused":false}"""
                )
            )
        )
        assertEquals("p7", discovery(fake).open(item, request = request))
        assertEquals("ref-1", fake.requests.first().jsonObject?.get("playlist_reference")?.jsonPrimitive?.content)

        val known = FeaturedItem(
            id = "f1",
            title = "Owned Mix",
            detail = "",
            installation = "i1",
            revision = 2,
            reference = "ref-1",
            playlist = "p3"
        )
        val none = FakeServer(routes = emptyMap())
        assertEquals("p3", discovery(none).open(known))
        assertTrue(none.requests.isEmpty())
    }
}
