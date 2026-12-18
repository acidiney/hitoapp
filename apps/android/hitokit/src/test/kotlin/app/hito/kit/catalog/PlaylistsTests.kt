package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Likes
import app.hito.kit.library.Track
import app.hito.kit.plugins.PluginConnection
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
import java.util.UUID

class PlaylistsTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val entry =
        """{"entry_id":"e1","position":0,"recording_id":"r1","title":"Fixture 440 Hz","inherited_title":"Fixture 440 Hz","artist":"Fixture Band","inherited_artist":"Fixture Band","album":null,"release_id":null,"duration_ms":90000,"available":true,"plays_from_services":false,"liked":false}"""
    private val missing =
        """{"entry_id":"e2","position":1,"recording_id":null,"title":"Gone Song","inherited_title":"Gone Song","artist":"Someone","inherited_artist":"Someone","album":null,"release_id":null,"duration_ms":120000,"available":false,"plays_from_services":false,"liked":false}"""

    private fun playlists(fake: FakeServer): Playlists =
        Playlists(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun playlistsAreListed() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playlists" to FakeServer.Answer.Json(
                    200,
                    """[{"id":"p1","name":"Road trip","kind":"local"},{"id":"p2","name":"Banger","kind":"followed"}]"""
                )
            )
        )
        val listed = playlists(fake).list()
        assertEquals(
            listOf(
                Playlist(id = "p1", name = "Road trip", kind = Playlist.Kind.LOCAL),
                Playlist(id = "p2", name = "Banger", kind = Playlist.Kind.FOLLOWED)
            ),
            listed
        )
    }

    @Test
    fun aPlaylistOpensWithItsEntriesAndCounts() = runTest {
        val body =
            """{"playlist":{"id":"p2","name":"Banger","kind":"followed"},"entries":[$entry,$missing],"origin":{"installation_id":"i1","installation_revision":1,"service_id":"s1","service_revision":1,"provider":"spotify","provider_playlist_id":"x","snapshot":"y","attribution":{"label":"Spotify"},"imported_at":1}}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/playlists/p2" to FakeServer.Answer.Json(200, body)))
        val detail = playlists(fake).detail("p2")
        assertEquals("Banger", detail.playlist.name)
        assertEquals("Followed from Spotify", detail.origin)
        assertEquals(listOf("Fixture 440 Hz", "Gone Song"), detail.tracks.map { it.title })
        assertEquals(listOf(true, false), detail.tracks.map { it.isPlayable })
        assertEquals(1, detail.ready)
    }

    @Test
    fun aPlaylistEntryKeepsItsArtistsForThePlayer() = runTest {
        val credited = entry.replace(
            """"liked":false""",
            """"liked":false,"artist_id":"a1","credited_artists":[{"id":"a1","name":"Fixture Band","role":"main"}]"""
        )
        val body = """{"playlist":{"id":"p2","name":"Banger","kind":"followed"},"entries":[$credited]}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/playlists/p2" to FakeServer.Answer.Json(200, body)))
        val track = playlists(fake).detail("p2").tracks.first()
        assertEquals("a1", track.artistId)
        assertEquals(listOf(Track.Credit(id = "a1", name = "Fixture Band")), track.credits)
    }

    @Test
    fun onlyTracksLinkedToTheLibraryCanBeFound() = runTest {
        val unlinkedReady = entry
            .replace(""""entry_id":"e1"""", """"entry_id":"e3"""")
            .replace(""""recording_id":"r1"""", """"recording_id":"r3"""")
            .replace(""""available":true""", """"available":false""")
        val body = """{"playlist":{"id":"p2","name":"Banger","kind":"followed"},"entries":[$entry,$missing,$unlinkedReady]}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/playlists/p2" to FakeServer.Answer.Json(200, body)))
        val tracks = playlists(fake).detail("p2").tracks
        assertEquals(listOf(false, false, true), tracks.map { it.canFind })
    }

    @Test
    fun homePointsAtThePlaylistWithTheMostUnreadyTracks() = runTest {
        fun detail(id: String, entries: List<String>): FakeServer.Answer =
            FakeServer.Answer.Json(
                200,
                """{"playlist":{"id":"$id","name":"$id","kind":"followed"},"entries":[${entries.joinToString(",")}]}"""
            )
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playlists/p1" to detail("p1", listOf(entry, missing)),
                "GET /api/v1/playlists/p2" to detail("p2", listOf(missing, missing.replace("e2", "e4"))),
                "GET /api/v1/playlists/p3" to FakeServer.Answer.Json(500, "{}"),
                "GET /api/v1/playlists/p4" to detail("p4", listOf(missing, missing, missing))
            )
        )
        val lists = listOf("p1", "p2", "p3", "p4").map { Playlist(id = it, name = it, kind = Playlist.Kind.FOLLOWED) }
        val worst = playlists(fake).leastReady(lists, checking = 3)
        assertEquals("p2", worst?.playlist?.id)
        assertEquals(2, worst?.unready)
        assertEquals(3, fake.requests.size)

        val none = playlists(
            FakeServer(routes = mapOf("GET /api/v1/playlists/p1" to detail("p1", listOf(entry))))
        ).leastReady(listOf(lists[0]), checking = 3)
        assertNull(none)
    }

    @Test
    fun aCopiedPlaylistSaysWhereItCameFrom() = runTest {
        val body =
            """{"playlist":{"id":"p1","name":"Copy","kind":"local"},"entries":[],"origin":{"installation_id":"i1","installation_revision":1,"service_id":"s1","service_revision":1,"provider":"spotify","provider_playlist_id":"x","snapshot":"y","attribution":{"label":"Spotify"},"imported_at":1}}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/playlists/p1" to FakeServer.Answer.Json(200, body)))
        val detail = playlists(fake).detail("p1")
        assertEquals("A copy of Spotify, yours to edit", detail.origin)
        assertEquals(PlaylistDetail.Cover.PlaylistCover, detail.cover)
    }

    private fun track(id: String, release: String?): Track = Track(
        id = id,
        title = id,
        artist = "Band",
        album = null,
        releaseId = release,
        durationMs = 1000,
        available = true,
        playsFromServices = false,
        liked = false
    )

    @Test
    fun fourDifferentAlbumsMakeAMosaic() {
        val tracks = listOf(
            track("t1", release = "a"),
            track("t2", release = "a"),
            track("t3", release = "b"),
            track("t4", release = null),
            track("t5", release = "c"),
            track("t6", release = "d")
        )
        val detail = PlaylistDetail(
            playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL),
            origin = "Your playlist",
            tracks = tracks
        )
        assertEquals(PlaylistDetail.Cover.Mosaic(listOf("t1", "t3", "t4", "t5")), detail.cover)
    }

    @Test
    fun fewerAlbumsUseTheFirstTrackCover() {
        val detail = PlaylistDetail(
            playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.FOLLOWED),
            origin = "Followed",
            tracks = listOf(track("t1", release = "a"), track("t2", release = "a"))
        )
        assertEquals(PlaylistDetail.Cover.TrackCover("t1"), detail.cover)
        val empty = PlaylistDetail(
            playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL),
            origin = "Your playlist",
            tracks = emptyList()
        )
        assertEquals(PlaylistDetail.Cover.PlaylistCover, empty.cover)
    }

    @Test
    fun aPlaylistYouMadeSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playlists/p1" to FakeServer.Answer.Json(
                    200,
                    """{"playlist":{"id":"p1","name":"Mine","kind":"local"},"entries":[]}"""
                )
            )
        )
        assertEquals("Your playlist", playlists(fake).detail("p1").origin)
    }

    private val request = UUID.fromString("11111111-2222-4333-8444-555555555555")
    private val spotify = PluginConnection(
        id = "i2",
        name = "Spotify public playlists",
        capabilities = listOf("playlists"),
        health = PluginConnection.Health.OK,
        revision = 3,
        checkedAt = null
    )
    private val youtube = PluginConnection(
        id = "i1",
        name = "YouTube",
        capabilities = listOf("playlists", "search"),
        health = PluginConnection.Health.OK,
        revision = 1,
        checkedAt = null
    )

    @Test
    fun copyingALinkImportsItWithTheConnectionRevision() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i2/playlists/import" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"11111111-2222-4333-8444-555555555555","playlist_id":"p9"}"""
                )
            )
        )
        val id = playlists(fake).add("https://open.spotify.com/playlist/abc", from = spotify, asMode = PlaylistMode.Copy, request = request)
        assertEquals("p9", id)
        val body = fake.requests.first().jsonObject!!
        assertEquals(3, body["installation_revision"]?.jsonPrimitive?.int)
        assertEquals("https://open.spotify.com/playlist/abc", body["playlist_reference"]?.jsonPrimitive?.content)
        assertEquals("11111111-2222-4333-8444-555555555555", body["request_id"]?.jsonPrimitive?.content)
        assertFalse(body.containsKey("interval"))
    }

    @Test
    fun followingALinkSendsHowOftenToCheck() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i2/playlists/follow" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"11111111-2222-4333-8444-555555555555","playlist_id":"p9"}"""
                )
            )
        )
        playlists(fake).add(
            "https://open.spotify.com/playlist/abc",
            from = spotify,
            asMode = PlaylistMode.Follow(FollowInterval.DAILY),
            request = request
        )
        assertEquals("daily", fake.requests.first().jsonObject!!["interval"]?.jsonPrimitive?.content)
    }

    @Test
    fun aReceiptForAnotherRequestIsNotTrusted() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i2/playlists/import" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"99999999-2222-4333-8444-555555555555","playlist_id":"p9"}"""
                )
            )
        )
        val thrown = runCatching {
            playlists(fake).add("https://open.spotify.com/playlist/abc", from = spotify, asMode = PlaylistMode.Copy, request = request)
        }.exceptionOrNull()
        assertTrue(thrown is PlaylistLink.Problem)
    }

    @Test
    fun aLinkPicksTheConnectionForItsService() {
        assertEquals(spotify, PlaylistLink.connection("https://open.spotify.com/playlist/abc", among = listOf(youtube, spotify)))
        assertEquals(youtube, PlaylistLink.connection("music.youtube.com/playlist?list=PL1", among = listOf(youtube, spotify)))
        assertEquals(spotify, PlaylistLink.connection("https://example.com/list", among = listOf(spotify)))
        assertNull(PlaylistLink.connection("https://example.com/list", among = listOf(youtube, spotify)))
        assertEquals("Spotify", PlaylistLink.service("spotify:playlist:abc"))
    }

    @Test
    fun importProblemsSayWhatHappened() {
        assertEquals(
            "Spotify didn't return this playlist. It may be private, a personal mix, or deleted. Nothing was saved.",
            PlaylistLink.problem(HitoAPI.Problem.Refused(404), service = "Spotify", following = true)
        )
        assertEquals(
            "Hito can't follow more playlists right now. You can still copy this one.",
            PlaylistLink.problem(HitoAPI.Problem.Refused(429), service = "Spotify", following = true)
        )
        assertEquals(
            "Hito can't import more playlists right now. Try again later.",
            PlaylistLink.problem(HitoAPI.Problem.Refused(429), service = "Spotify", following = false)
        )
        assertEquals(
            "The Spotify connection needs its credentials updated. Open Plugins to sign in again. Nothing was saved.",
            PlaylistLink.problem(HitoAPI.Problem.CredentialsRequired, service = "Spotify", following = true)
        )
        assertEquals(
            "Spotify refused. Its connection may need your review. Nothing was saved.",
            PlaylistLink.problem(HitoAPI.Problem.Refused(403), service = "Spotify", following = false)
        )
        assertEquals(
            "The Spotify plugin is busy. Nothing was saved. Try again in a moment.",
            PlaylistLink.problem(HitoAPI.Problem.Unexpected(503), service = "Spotify", following = false)
        )
        assertEquals(
            "Hito didn't get an answer. Trying again won't import it twice.",
            PlaylistLink.problem(HitoAPI.Problem.NoAnswer, service = "Spotify", following = false)
        )
    }

    @Test
    fun addingTracksInsertsEachOneInOrder() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        playlists(fake).insert(listOf("r1", "r2"), into = "p1", device = "device-1", from = 1000)
        val body = fake.requests.first().jsonObject!!
        assertEquals("device-1", body["device_id"]?.jsonPrimitive?.content)
        val actions = body["operations"]!!.jsonArray.map { it.jsonObject["action"]!!.jsonObject }
        assertEquals(listOf("entry_insert", "entry_insert"), actions.map { it["kind"]?.jsonPrimitive?.content })
        assertEquals(listOf("r1", "r2"), actions.map { it["recording_id"]?.jsonPrimitive?.content })
        assertEquals(listOf("p1", "p1"), actions.map { it["playlist_id"]?.jsonPrimitive?.content })
        assertEquals(listOf(1000, 1001), actions.map { it["position"]?.jsonPrimitive?.int })
        assertEquals(2, actions.mapNotNull { it["entry_id"]?.jsonPrimitive?.content }.toSet().size)
    }

    @Test
    fun anInsertTheServerDidNotAcknowledgeFails() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Json(200, """{"acknowledged":[]}""")))
        val thrown = runCatching {
            playlists(fake).insert(listOf("r1"), into = "p1", device = "device-1", from = 0)
        }.exceptionOrNull()
        assertEquals(Likes.Problem.NotAcknowledged, thrown)
    }

    @Test
    fun aPastedPlaylistLinkIsRecognised() {
        assertTrue(PlaylistLink.looksLikePlaylist("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertTrue(PlaylistLink.looksLikePlaylist("music.youtube.com/playlist?list=PL123"))
        assertTrue(PlaylistLink.looksLikePlaylist("spotify:playlist:abc123"))
        assertFalse(PlaylistLink.looksLikePlaylist("stromae"))
        assertFalse(PlaylistLink.looksLikePlaylist("https://open.spotify.com/track/abc"))
        assertFalse(PlaylistLink.looksLikePlaylist("https://example.com/playlist/1"))
    }
}
