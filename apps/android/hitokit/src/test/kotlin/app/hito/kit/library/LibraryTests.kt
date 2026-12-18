package app.hito.kit.library

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun library(fake: FakeServer): Library =
        Library(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val trackJson =
        """{"id":"r1","library_id":"l1","title":"Fixture 440 Hz","inherited_title":"Fixture 440 Hz","inherited_artist":"Fixture Band","artist":"Fixture Band","duration_ms":281000,"available":true,"plays_from_services":false,"liked":true,"album":"Fixture Album","release_id":"a1"}"""

    @Test
    fun tracksArriveAPageAtATimeWithTheSessionToken() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Json(
                    200,
                    """{"items":[$trackJson],"total":31,"offset":0,"limit":50}"""
                )
            )
        )
        val page = library(fake).tracks(offset = 0)
        assertEquals(31, page.total)
        assertEquals(
            listOf(
                Track(
                    id = "r1",
                    title = "Fixture 440 Hz",
                    artist = "Fixture Band",
                    album = "Fixture Album",
                    releaseId = "a1",
                    durationMs = 281000,
                    available = true,
                    playsFromServices = false,
                    liked = true
                )
            ),
            page.items
        )
        val request = fake.requests.first()
        assertEquals("Bearer session-token-1", request.authorization)
        assertEquals("offset=0&limit=50", request.query)
    }

    @Test
    fun tracksCanBeSortedTheWaysTheServerSorts() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Json(
                    200,
                    """{"items":[],"total":0,"offset":0,"limit":50}"""
                )
            )
        )
        for (sort in TrackSort.entries) {
            library(fake).tracks(offset = 0, sort = sort)
        }
        assertEquals(
            listOf(
                "offset=0&limit=50&sort=recent",
                "offset=0&limit=50&sort=title",
                "offset=0&limit=50&sort=artist",
                "offset=0&limit=50&sort=year",
                "offset=0&limit=50&sort=album",
                "offset=0&limit=50&sort=duration"
            ),
            fake.requests.map { it.query }
        )
        assertEquals(
            listOf("Recently added", "Title", "Artist", "Year", "Album", "Duration"),
            TrackSort.entries.map { it.label }
        )
    }

    @Test
    fun aServerThatCantSortThatWaySaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Json(
                    400,
                    """{"error":"Request query does not match the expected fields"}"""
                )
            )
        )
        val thrown = runCatching { library(fake).tracks(offset = 0, sort = TrackSort.ALBUM) }.exceptionOrNull()
        assertEquals(TrackSort.Unsupported(sort = TrackSort.ALBUM), thrown)
        assertEquals(
            "This server can't sort by album yet. Update the server to use it.",
            TrackSort.Unsupported(sort = TrackSort.ALBUM).message
        )
    }

    @Test
    fun aServerSaysWhetherItFiltersByAvailability() = runTest {
        val page = """{"items":[],"total":0,"offset":0,"limit":1}"""
        val newer = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Headed(
                    200,
                    page,
                    mapOf("Hito-Recordings-Availability" to "all")
                )
            )
        )
        assertTrue(library(newer).filtersByAvailability())
        assertEquals("offset=0&limit=1", newer.requests.first().query)
        val older = FakeServer(routes = mapOf("GET /api/v1/recordings" to FakeServer.Answer.Json(200, page)))
        assertFalse(library(older).filtersByAvailability())
        val odd = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Headed(
                    200,
                    page,
                    mapOf("Hito-Recordings-Availability" to "no_source")
                )
            )
        )
        assertFalse(library(odd).filtersByAvailability())
        assertEquals("Has a source", Availability.PLAYABLE.label)
        assertEquals("No source", Availability.NO_SOURCE.label)
    }

    @Test
    fun aFilteredListNeedsTheServerToConfirmTheFilter() = runTest {
        val page = """{"items":[],"total":0,"offset":0,"limit":50}"""
        val confirmed = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Headed(
                    200,
                    page,
                    mapOf("Hito-Recordings-Availability" to "no_source")
                )
            )
        )
        library(confirmed).tracks(offset = 0, availability = Availability.NO_SOURCE)
        assertEquals("offset=0&limit=50&availability=no_source", confirmed.requests.first().query)

        val ignored = FakeServer(routes = mapOf("GET /api/v1/recordings" to FakeServer.Answer.Json(200, page)))
        val ignoredError = runCatching {
            library(ignored).tracks(offset = 0, availability = Availability.NO_SOURCE)
        }.exceptionOrNull()
        assertEquals(Availability.Unconfirmed(), ignoredError)

        val other = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Headed(
                    200,
                    page,
                    mapOf("Hito-Recordings-Availability" to "all")
                )
            )
        )
        val otherError = runCatching {
            library(other).tracks(offset = 0, availability = Availability.PLAYABLE)
        }.exceptionOrNull()
        assertEquals(Availability.Unconfirmed(), otherError)
    }

    @Test
    fun likedTracksAndSearchesNarrowTheList() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings" to FakeServer.Answer.Json(
                    200,
                    """{"items":[],"total":0,"offset":0,"limit":50}"""
                )
            )
        )
        library(fake).tracks(offset = 50, liked = true)
        library(fake).tracks(offset = 0, search = "fixture band")
        library(fake).tracks(offset = 0, artist = "ar1")
        assertEquals(
            listOf(
                "offset=50&limit=50&liked=true",
                "offset=0&limit=50&q=fixture%20band",
                "offset=0&limit=50&artist=ar1"
            ),
            fake.requests.map { it.query }
        )
    }

    @Test
    fun artistsAreFoundByName() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/artists" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"id":"ar1","library_id":"l1","name":"Fixture Band","release_count":2,"recording_count":9}],"total":1,"offset":0,"limit":50}"""
                )
            )
        )
        val page = library(fake).artists(offset = 0, search = "fixture")
        assertEquals(listOf(Artist(id = "ar1", name = "Fixture Band", trackCount = 9, albumCount = 2)), page.items)
        assertEquals("offset=0&limit=50&q=fixture", fake.requests.first().query)
    }

    @Test
    fun anArtistWithoutTracksOfItsOwnCountsItsAlbumsNeverZeroTracks() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/artists" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"id":"ar1","library_id":"l1","name":"Track Band","release_count":2,"recording_count":12},{"id":"ar2","library_id":"l1","name":"Album Band","release_count":3,"recording_count":0},{"id":"ar3","library_id":"l1","name":"One Album Band","release_count":1,"recording_count":0},{"id":"ar4","library_id":"l1","name":"Guest","release_count":0,"recording_count":0,"featured_recording_count":2},{"id":"ar5","library_id":"l1","name":"One Track","release_count":0,"recording_count":1}],"total":5,"offset":0,"limit":50}"""
                )
            )
        )
        val page = library(fake).artists(offset = 0)
        assertEquals(
            listOf("12 tracks", "3 albums", "1 album", "2 appearances", "1 track"),
            page.items.map { it.countLabel }
        )
    }

    @Test
    fun albumsAreListedNewestFirst() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/releases" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"id":"a1","library_id":"l1","title":"Fixture Album","artist":"Fixture Band","artist_id":null,"track_count":12,"duration_ms":2400000,"inferred_artist":null,"year":2019}],"total":1,"offset":0,"limit":50}"""
                )
            )
        )
        val page = library(fake).albums(offset = 0)
        assertEquals(
            listOf(
                Album(
                    id = "a1",
                    title = "Fixture Album",
                    artist = "Fixture Band",
                    trackCount = 12,
                    year = 2019,
                    durationMs = 2400000
                )
            ),
            page.items
        )
        assertEquals("offset=0&limit=50&sort=recent", fake.requests.first().query)
    }

    @Test
    fun albumsCanBeSearched() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/releases" to FakeServer.Answer.Json(
                    200,
                    """{"items":[],"total":0,"offset":0,"limit":50}"""
                )
            )
        )
        library(fake).albums(offset = 0, search = "Fixture")
        assertEquals("offset=0&limit=50&q=Fixture", fake.requests.first().query)
    }

    @Test
    fun anAlbumIsCreditedLikeTheWeb() = runTest {
        fun release(artist: String, inferred: String): String =
            """{"id":"a1","library_id":"l1","title":"T","artist":$artist,"artist_id":null,"track_count":1,"duration_ms":1,"inferred_artist":$inferred,"year":null}"""

        val rows = listOf(
            release(""""Own Band"""", """{"kind":"named","name":"Other"}"""),
            release("null", """{"kind":"named","name":"Inferred Band"}"""),
            release("null", """{"kind":"various"}"""),
            release("null", "null"),
            release(""""  """", "null")
        ).joinToString(",")
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/releases" to FakeServer.Answer.Json(200, """{"items":[$rows],"total":5,"offset":0,"limit":50}"""))
        )
        val page = library(fake).albums(offset = 0)
        assertEquals(listOf("Own Band", "Inferred Band", "Various artists", null, null), page.items.map { it.credit })
    }

    @Test
    fun anAlbumComesWithItsTracksInOrder() = runTest {
        val release =
            """{"id":"a1","library_id":"l1","title":"Fixture Album","artist":null,"artist_id":null,"track_count":2,"duration_ms":500000,"inferred_artist":null,"year":null}"""
        val second = trackJson.replace(""""id":"r1"""", """"id":"r2"""").dropLast(1) + ""","entry_id":"e2","track_number":2,"disc_number":1}"""
        val first = trackJson.dropLast(1) + ""","entry_id":"e1","track_number":1,"disc_number":1}"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/releases/a1" to FakeServer.Answer.Json(
                    200,
                    """{"release":$release,"tracks":{"items":[$first,$second],"total":2,"offset":0,"limit":200},"catalog_anchor":null,"saved_edition":null}"""
                )
            )
        )
        val album = library(fake).album("a1")
        assertEquals(
            Album(id = "a1", title = "Fixture Album", artist = null, trackCount = 2, year = null, durationMs = 500000),
            album.album
        )
        assertEquals(listOf("r1", "r2"), album.tracks.map { it.id })
        assertEquals(listOf(1, 2), album.tracks.map { it.trackNumber })
        assertEquals("offset=0&limit=200", fake.requests.first().query)
    }

    @Test
    fun anEndedSessionIsReportedAsSignedOut() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/recordings" to FakeServer.Answer.Json(401, """{"error":"Sign in"}""")))
        val thrown = runCatching { library(fake).tracks(offset = 0) }.exceptionOrNull()
        assertEquals(HitoAPI.Problem.SignedOut, thrown)
    }

    @Test
    fun aLockedSessionIsReportedAsLocked() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/releases" to FakeServer.Answer.Json(423, """{"error":"Locked"}""")))
        val thrown = runCatching { library(fake).albums(offset = 0) }.exceptionOrNull()
        assertEquals(HitoAPI.Problem.Locked, thrown)
    }

    @Test
    fun anAlbumCoverIsAskedForWithTheSessionToken() {
        val request = HitoAPI(address = address, token = "session-token-1")
            .request(Album(id = "a 1", title = "", artist = null, trackCount = 0, year = null, durationMs = null).artworkPath)
        assertEquals("http://192.168.1.20:8080/api/v1/releases/a%201/artwork", request.url.toString())
        assertEquals("Bearer session-token-1", request.header("Authorization"))
    }

    @Test
    fun everyRealTrackOffersAWayToItsSourcesLikeTheWebRowMenu() {
        fun track(id: String, available: Boolean, services: Boolean): Track = Track(
            id = id,
            title = "Song",
            artist = "Band",
            album = null,
            releaseId = null,
            durationMs = 1000,
            available = available,
            playsFromServices = services,
            liked = false
        )
        assertEquals("Find audio", track("r1", available = false, services = false).sourceAction)
        assertEquals("Fix source", track("r1", available = true, services = false).sourceAction)
        assertEquals("Fix source", track("r1", available = false, services = true).sourceAction)
        assertNull(track("entry:7", available = false, services = false).sourceAction)
    }
}
