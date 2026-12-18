package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ArtistGroupsTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val recording =
        """{"id":"r1","library_id":"l1","title":"Fixture Song","inherited_title":"Fixture Song","inherited_artist":"Fixture Band","artist":"Fixture Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":"Owned Album","release_id":"rel1"}"""
    private val release =
        """{"id":"rel1","library_id":"l1","title":"Owned Album","artist":"Fixture Band","track_count":9,"year":2001,"duration_ms":1800000}"""

    private val detail: String
        get() =
            """{"group":{"id":"g1","provider":{"kind":"builtin_musicbrainz"},"provider_artist_id":"m1","name":{"value":"Fixture Band","recording_id":"r1","artist_id":"a1","association_id":"x1"},"library_count":1,"recording_count":3,"release_count":1},"libraries":{"items":[],"total":0,"offset":0,"limit":20},"recordings":{"items":[{"recording":$recording,"artist_id":"a1","association_id":"x1","choice_revision":1}],"total":3,"offset":0,"limit":20},"releases":{"items":[$release],"total":1,"offset":0,"limit":20}}"""

    private fun discography(items: String, continuation: String = "null"): String =
        """{"status":"available","association_id":"x1","continuation":$continuation,"page":{"artist_id":"m1","items":[$items]}}"""

    private fun groups(fake: FakeServer): ArtistGroups =
        ArtistGroups(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun aGroupReadsItsNameCountsTracksAndLibraryAlbums() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/artist-identity-groups/g1" to FakeServer.Answer.Json(200, detail)))
        val read = groups(fake).detail("g1")
        assertEquals("Fixture Band", read.group.name)
        assertEquals("r1", read.group.recordingId)
        assertEquals("x1", read.group.associationId)
        assertEquals(listOf("r1"), read.tracks.map { it.id })
        assertEquals(3, read.tracksTotal)
        assertEquals(listOf("rel1"), read.albums.map { it.id })
        assertEquals("3 tracks · 1 album in your library", read.stats)
    }

    @Test
    fun theDiscographyListsReleaseGroupsWithTheirYearsAndContinuation() = runTest {
        val items =
            """{"id":"rg1","title":"First Album","kind":"album","first_release_date":"1999-05-01","secondary_types":[]},{"id":"rg2","title":"A Single","kind":"single","first_release_date":null,"secondary_types":[]}"""
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-associations/x1/discography" to FakeServer.Answer.Json(
                    200,
                    discography(items, continuation = """"next"""")
                )
            )
        )
        val group = groups(
            FakeServer(routes = mapOf("GET /api/v1/artist-identity-groups/g1" to FakeServer.Answer.Json(200, detail)))
        ).detail("g1").group
        val read = groups(fake).discography(group, continuation = null)
        assertEquals(
            DiscographyRead.Available(
                listOf(
                    ReleaseGroup(id = "rg1", title = "First Album", kind = ReleaseGroup.Kind.ALBUM, year = "1999"),
                    ReleaseGroup(id = "rg2", title = "A Single", kind = ReleaseGroup.Kind.SINGLE, year = null)
                ),
                continuation = "next"
            ),
            read
        )
        val body = fake.requests.last().jsonObject!!
        assertEquals(50, body["limit"]?.jsonPrimitive?.int)
        assertFalse(body.containsKey("continuation"))
    }

    @Test
    fun aFollowingDiscographyPageSendsItsContinuation() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-associations/x1/discography" to FakeServer.Answer.Json(
                    200,
                    discography("")
                )
            )
        )
        val group = ArtistGroup(
            id = "g1",
            name = "Fixture Band",
            recordingId = "r1",
            associationId = "x1",
            recordingCount = 3,
            releaseCount = 1
        )
        groups(fake).discography(group, continuation = "next")
        val body = fake.requests.last().jsonObject!!
        assertEquals(50, body["limit"]?.jsonPrimitive?.int)
        assertEquals("next", body["continuation"]?.jsonPrimitive?.content)
    }

    @Test
    fun aDiscographyThatIsOffOrUnavailableSaysWhy() = runTest {
        val group = ArtistGroup(
            id = "g1",
            name = "Fixture Band",
            recordingId = "r1",
            associationId = "x1",
            recordingCount = 3,
            releaseCount = 1
        )
        val cases = listOf(
            "disabled" to "Track details from plugins are off in your settings.",
            "unsupported" to "This artist's catalog can't list releases.",
            "unavailable" to "Couldn't load the discography. Your own albums are still listed."
        )
        for ((status, reason) in cases) {
            val fake = FakeServer(
                routes = mapOf(
                    "POST /api/v1/recordings/r1/artist-associations/x1/discography" to FakeServer.Answer.Json(
                        200,
                        """{"status":"$status"}"""
                    )
                )
            )
            assertEquals(DiscographyRead.Unavailable(reason), groups(fake).discography(group, continuation = null))
        }
    }

    @Test
    fun releaseGroupsAlreadyInTheLibraryOpenTheirAlbum() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-associations/x1/discography/library" to FakeServer.Answer.Json(
                    200,
                    """{"association_id":"x1","groups":[{"release_group_id":"rg1","albums":[{"release_id":"rel1","edition_id":"e1","track_count":9,"playable_count":7}]},{"release_group_id":"rg2","albums":[]}]}"""
                )
            )
        )
        val group = ArtistGroup(
            id = "g1",
            name = "Fixture Band",
            recordingId = "r1",
            associationId = "x1",
            recordingCount = 3,
            releaseCount = 1
        )
        val owned = groups(fake).library(group, releaseGroups = listOf("rg1", "rg2"))
        assertEquals(mapOf("rg1" to "rel1"), owned)
        val ids = fake.requests.last().jsonObject!!["release_group_ids"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("rg1", "rg2"), ids)
    }

    @Test
    fun releasesAreSectionedLikeTheWeb() {
        val items = listOf(
            ReleaseGroup(id = "1", title = "S", kind = ReleaseGroup.Kind.SINGLE, year = null),
            ReleaseGroup(id = "2", title = "A", kind = ReleaseGroup.Kind.ALBUM, year = null),
            ReleaseGroup(id = "3", title = "X", kind = null, year = null),
            ReleaseGroup(id = "4", title = "E", kind = ReleaseGroup.Kind.EP, year = null)
        )
        val sections = ReleaseGroup.sections(items)
        assertEquals(listOf("Albums", "EPs", "Singles", "Other"), sections.map { it.title })
        assertEquals(
            listOf(listOf("2"), listOf("4"), listOf("1"), listOf("3")),
            sections.map { section -> section.items.map { it.id } }
        )
    }

    @Test
    fun chosenArtistsArePagedLikeTheLibrary() = runTest {
        val page =
            """{"items":[{"id":"g1","provider":{"kind":"builtin_musicbrainz"},"provider_artist_id":"m1","name":{"value":"Fixture Band","recording_id":"r1","artist_id":"a1","association_id":"x1"},"library_count":1,"recording_count":3,"release_count":1}],"total":41,"offset":40,"limit":40}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/artist-identity-groups" to FakeServer.Answer.Json(200, page)))
        val read = groups(fake).chosen(offset = 40)
        assertEquals(
            listOf(
                ArtistGroup(
                    id = "g1",
                    name = "Fixture Band",
                    recordingId = "r1",
                    associationId = "x1",
                    recordingCount = 3,
                    releaseCount = 1
                )
            ),
            read.items
        )
        assertEquals(41, read.total)
        assertEquals("offset=40&limit=50", fake.requests.last().query)
    }

    @Test
    fun anArtistFindsTheIdentityGroupsThatShareItsName() = runTest {
        val page =
            """{"items":[{"id":"g1","provider":{"kind":"builtin_musicbrainz"},"provider_artist_id":"m1","name":{"value":"Fixture Band","recording_id":"r1","artist_id":"a1","association_id":"x1"},"library_count":1,"recording_count":3,"release_count":1},{"id":"g2","provider":{"kind":"builtin_musicbrainz"},"provider_artist_id":"m2","name":{"value":"Fixture Band Tribute","recording_id":"r2","artist_id":"a2","association_id":"x2"},"library_count":1,"recording_count":1,"release_count":0}],"total":2,"offset":0,"limit":20}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/artist-identity-groups" to FakeServer.Answer.Json(200, page)))
        val found = groups(fake).named("fixture band")
        assertEquals(listOf("g1"), found.map { it.id })
        assertEquals("q=fixture%20band&limit=20", fake.requests.last().query)
    }
}
