package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.catalog.Playlist
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.Track
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRoutesTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val playlist = Playlist(id = "p1", name = "Late night", kind = Playlist.Kind.LOCAL)

    private fun track(
        id: String = "r1",
        artistId: String? = "a1",
        releaseId: String? = "rel1",
        credits: List<Track.Credit>? = null
    ): Track = Track(
        id = id,
        title = "Fixture Song",
        artist = "Fixture Band",
        album = if (releaseId == null) null else "Fixture Album",
        releaseId = releaseId,
        durationMs = 1000,
        available = true,
        playsFromServices = false,
        liked = false,
        artistId = artistId,
        credits = credits
    )

    private fun identity(fake: FakeServer): ArtistIdentity =
        ArtistIdentity(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun aTrackReadsItsArtistAndCreditedArtistsFromTheServer() {
        val json =
            """{"id":"r1","library_id":"l1","title":"Duet","inherited_title":"Duet","inherited_artist":"Duo A & Duo B","artist":"Duo A & Duo B","artist_id":"a1","duration_ms":1000,"available":true,"plays_from_services":false,"liked":false,"album":null,"release_id":null,"credited_artists":[{"id":"a1","name":"Duo A","role":"main","join":" & "},{"id":"a2","name":"Duo B","role":"featured"}]}"""
        val read = HitoJson.decodeFromString(Track.serializer(), json)
        assertEquals("a1", read.artistId)
        assertEquals(
            listOf(Track.Credit(id = "a1", name = "Duo A"), Track.Credit(id = "a2", name = "Duo B")),
            read.credits
        )
    }

    @Test
    fun aLibraryTrackGoesToItsArtistAndAlbum() {
        val routes = PlayerRoutes(track = track())
        assertEquals(
            listOf(PlayerRoute.ArtistRoute(Artist(id = "a1", name = "Fixture Band", trackCount = 0, albumCount = 0))),
            routes.artists
        )
        assertEquals(
            PlayerRoute.AlbumRoute(
                Album(id = "rel1", title = "Fixture Album", artist = "Fixture Band", trackCount = 0, year = null, durationMs = null)
            ),
            routes.album
        )
        assertEquals(routes.album, routes.playingFrom)
        assertFalse(routes.needsIdentity)
    }

    @Test
    fun aTrackCreditingSeveralArtistsOffersEachOnceInCreditOrder() {
        val credits = listOf(
            Track.Credit(id = "a1", name = "Duo A"),
            Track.Credit(id = "a2", name = "Duo B"),
            Track.Credit(id = "a1", name = "Duo A")
        )
        val routes = PlayerRoutes(track = track(credits = credits))
        assertEquals(listOf("Duo A", "Duo B"), routes.artists.map { it.title })
        assertEquals(
            PlayerRoute.ArtistRoute(Artist(id = "a2", name = "Duo B", trackCount = 0, albumCount = 0)),
            routes.artists.last()
        )
    }

    @Test
    fun playingFromAPlaylistOpensThePlaylist() {
        val routes = PlayerRoutes(track = track(), playlist = playlist)
        assertEquals(PlayerRoute.PlaylistRoute(playlist), routes.playingFrom)
        assertEquals("Fixture Album", routes.album?.title)
    }

    @Test
    fun aTrackWithoutAnAlbumHidesGoToAlbum() {
        val routes = PlayerRoutes(track = track(releaseId = null))
        assertNull(routes.album)
        assertNull(routes.playingFrom)
    }

    @Test
    fun aTrackWithoutALibraryArtistAsksForTheServicesArtistAndHidesTheOptionUntilOneIsFound() {
        val routes = PlayerRoutes(track = track(artistId = null))
        assertTrue(routes.artists.isEmpty())
        assertTrue(routes.needsIdentity)
        val group = ArtistGroup(
            id = "g1",
            name = "Fixture Band",
            recordingId = "r1",
            associationId = "x1",
            recordingCount = 0,
            releaseCount = 0
        )
        val found = PlayerRoutes(track = track(artistId = null), identity = group)
        assertEquals(listOf(PlayerRoute.ArtistGroupRoute(group)), found.artists)
        assertFalse(found.needsIdentity)
    }

    @Test
    fun aPlaylistEntryWithoutARecordingNeverAsksTheServer() {
        val routes = PlayerRoutes(track = track(id = "entry:e1", artistId = null, releaseId = null))
        assertTrue(routes.artists.isEmpty())
        assertNull(routes.album)
        assertFalse(routes.needsIdentity)
    }

    @Test
    fun theServicesChosenArtistOpensItsDiscography() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/artist-identity" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","revision":3,"state":{"status":"selected","group_id":"g1","association_id":"x1"}}"""
                )
            )
        )
        val group = identity(fake).group(forTrack = track(artistId = null))
        assertEquals(
            ArtistGroup(
                id = "g1",
                name = "Fixture Band",
                recordingId = "r1",
                associationId = "x1",
                recordingCount = 0,
                releaseCount = 0
            ),
            group
        )
        assertEquals("Bearer session-token-1", fake.requests.first().authorization)
    }

    @Test
    fun anArtistNotYetChosenOrWaitingForReviewHasNoDiscography() = runTest {
        val unselected = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/artist-identity" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","revision":0,"state":{"status":"unselected"}}"""
                )
            )
        )
        assertNull(identity(unselected).group(forTrack = track(artistId = null)))

        val review = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/artist-identity" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","revision":1,"state":{"status":"needs_review","group_id":"g1","association_id":"x1"}}"""
                )
            )
        )
        assertNull(identity(review).group(forTrack = track(artistId = null)))
    }
}
