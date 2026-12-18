package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.AlbumDetail
import app.hito.kit.library.Track
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AlbumEditionsTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val saved = SavedEdition(recordingId = "r1", associationId = "a1", releaseGroupId = "g1", editionId = "e1")
    private val anchor = CatalogAnchor(recordingId = "r1", associationId = "a1")
    private val deluxe = EditionOption(id = "e1", releaseGroupId = "g1", name = "Deluxe", detail = null)

    private fun recording(id: String, title: String): String =
        """{"id":"$id","library_id":"l1","title":"$title","inherited_title":"$title","inherited_artist":"Fixture Band","artist":"Fixture Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":null,"release_id":null}"""

    private fun list(adoption: String = "null"): String {
        val tracks = listOf(
            """{"id":"o1","position":1,"number":"1","kind":"audio","title":"First","duration_ms":200000,"recording_id":"m1"}""",
            """{"id":"o2","position":2,"number":"2","kind":"audio","title":"Second","duration_ms":180000,"recording_id":"m2"}""",
            """{"id":"o3","position":3,"number":"3","kind":"audio","title":"Third","duration_ms":null,"recording_id":null}""",
            """{"id":"o4","position":4,"number":"4","kind":"audio","title":"Fourth","duration_ms":null,"recording_id":"m4"}""",
            """{"id":"o0","position":0,"number":null,"kind":"pregap","title":"Hidden","duration_ms":null,"recording_id":null}"""
        ).joinToString(",")
        return """{"status":"available","association_id":"a1","edition_digest":"d","is_album_release":true,"edition":{"id":"e1","release_group_id":"g1","title":"Standard","media":[{"position":1,"tracks":[$tracks]}]},"stats":{"audio_tracks":4,"total_duration_ms":null},"matches":[{"occurrence_id":"o1","recording":${recording("r1", "First")}}],"library_only":[],"attached_occurrences":["o4"],"adoption":$adoption}"""
    }

    private fun editions(fake: FakeServer): AlbumEditions =
        AlbumEditions(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun theSavedEditionSaysHowMuchOfTheAlbumYouHave() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/albums/rel1/edition/track-list" to FakeServer.Answer.Json(200, list())))
        val read = editions(fake).read("rel1") as EditionRead.Available
        val album = read.album
        assertEquals("Standard", album.editionName)
        assertEquals(listOf("First", "Second", "Third", "Fourth"), album.tracks.map { it.title })
        assertEquals("1 of 4 in your library", album.summary)
        assertEquals("r1", album.tracks.first().owned?.id)
        assertEquals(listOf("o2", "o3"), album.addable.map { it.id })
        assertEquals("Already attached to another recording", album.tracks.last().note)
    }

    @Test
    fun anEditionThatCantBeReadSaysWhy() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/albums/rel1/edition/track-list" to FakeServer.Answer.Json(200, """{"status":"disabled"}"""))
        )
        assertEquals(
            EditionRead.Unavailable("Track details from plugins are off in your settings."),
            editions(fake).read("rel1")
        )
    }

    @Test
    fun aMissingTrackIsFoundThroughTheEdition() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/albums/rel1/edition/track-list" to FakeServer.Answer.Json(200, list()),
                "POST /api/v1/albums/rel1/edition-track-audio" to FakeServer.Answer.Json(
                    200,
                    """{"status":"saved","recording":${recording("r2", "Second")}}"""
                )
            )
        )
        val album = (editions(fake).read("rel1") as EditionRead.Available).album
        val result = editions(fake).add(album.addable[0], of = album, release = "rel1", saved = saved)
        assertEquals(TrackAudio.Saved(HitoJson.decodeFromString<Track>(recording("r2", "Second"))), result)
        assertEquals(
            mapOf(
                "recording_id" to "r1",
                "association_id" to "a1",
                "release_group_id" to "g1",
                "edition_id" to "e1",
                "occurrence_id" to "o2"
            ),
            fake.requests.last().json
        )
    }

    @Test
    fun aPluginAlbumAdoptsTheTrackDirectly() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/albums/rel1/edition/track-list" to FakeServer.Answer.Json(
                    200,
                    list(adoption = """{"installation_id":"i1","installation_revision":3}""")
                ),
                "POST /api/v1/plugins/i1/recordings" to FakeServer.Answer.Json(200, recording("r2", "Second"))
            )
        )
        val album = (editions(fake).read("rel1") as EditionRead.Available).album
        assertEquals(listOf("o2", "o3"), album.addable.map { it.id })
        assertEquals("Not in your library · No provider identity for this track", album.tracks[2].note)
        editions(fake).add(album.addable[0], of = album, release = "rel1", saved = saved)
        assertEquals("m2", fake.requests.last().jsonObject!!["provider_recording_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun aTrackWithNoAudioSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/albums/rel1/edition/track-list" to FakeServer.Answer.Json(200, list()),
                "POST /api/v1/albums/rel1/edition-track-audio" to FakeServer.Answer.Json(200, """{"status":"no_match"}""")
            )
        )
        val album = (editions(fake).read("rel1") as EditionRead.Available).album
        assertEquals(
            TrackAudio.Missing("No audio found"),
            editions(fake).add(album.addable[1], of = album, release = "rel1", saved = saved)
        )
    }

    @Test
    fun aReleaseCarriesItsSavedEdition() {
        val json =
            """{"release":{"id":"rel1","title":"Album","artist":"Band","year":null,"track_count":1,"duration_ms":1000,"library_id":"l1"},"tracks":{"items":[],"total":0,"offset":0,"limit":200},"catalog_anchor":null,"saved_edition":{"revision":2,"state":{"status":"ready","edition":{"recording_id":"r1","association_id":"a1","release_group_id":"g1","edition_id":"e1"}}}}"""
        val detail = HitoJson.decodeFromString<AlbumDetail>(json)
        assertEquals(saved, detail.savedEdition)
    }

    @Test
    fun aReleaseSaysWhetherAnEditionCanBeChosen() {
        fun detail(anchorJson: String, stateJson: String): AlbumDetail {
            val json =
                """{"release":{"id":"rel1","title":"Album","artist":"Band","year":null,"track_count":1,"duration_ms":1000,"library_id":"l1"},"tracks":{"items":[],"total":0,"offset":0,"limit":200},"catalog_anchor":$anchorJson,"saved_edition":{"revision":3,"state":$stateJson}}"""
            return HitoJson.decodeFromString<AlbumDetail>(json)
        }
        val unset = detail("""{"recording_id":"r1","association_id":"a1"}""", """{"status":"unset"}""")
        assertEquals(anchor, unset.anchor)
        assertEquals(3, unset.choiceRevision)
        assertFalse(unset.needsChoice)
        val stale = detail("null", """{"status":"needs_choice"}""")
        assertNull(stale.anchor)
        assertTrue(stale.needsChoice)
    }

    private fun discography(titles: List<Triple<String, String, String>>): String {
        val items = titles.joinToString(",") {
            """{"id":"${it.first}","title":"${it.second}","artist_credit":null,"kind":"${it.third}","secondary_types":[],"first_release_date":null,"revision":null}"""
        }
        return """{"status":"available","association_id":"a1","continuation":null,"page":{"artist_id":"x","snapshot":null,"items":[$items],"total_count":${titles.size},"next_cursor":null}}"""
    }

    private val editionPage =
        """{"status":"available","association_id":"a1","continuation":null,"page":{"release_group_id":"g2","snapshot":null,"items":[{"id":"e1","title":"Album","artist_credit":null,"disambiguation":"deluxe","release_date":"2019-05","country":"GB","revision":null},{"id":"e2","title":"Album","artist_credit":null,"disambiguation":null,"release_date":null,"country":null,"revision":null}],"total_count":2,"next_cursor":null}}"""

    @Test
    fun theAlbumsEditionsAreFoundThroughItsArtist() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-associations/a1/discography" to FakeServer.Answer.Json(
                    200,
                    discography(
                        listOf(
                            Triple("g1", "Album Live", "album"),
                            Triple("g2", "  album ", "album"),
                            Triple("g3", "Album", "single")
                        )
                    )
                ),
                "POST /api/v1/recordings/r1/artist-associations/a1/release-group-editions" to FakeServer.Answer.Json(
                    200,
                    editionPage
                )
            )
        )
        val options = editions(fake).options(forTitle = "Album", anchor = anchor)
        assertEquals(
            listOf(
                EditionOption(id = "e1", releaseGroupId = "g2", name = "Deluxe", detail = "2019 · GB"),
                EditionOption(id = "e2", releaseGroupId = "g2", name = "Album", detail = null)
            ),
            options
        )
        assertEquals(listOf("Deluxe · 2019 · GB", "Album"), options.map { it.label })
        assertEquals(20, fake.requests.first().jsonObject!!["limit"]?.jsonPrimitive?.int)
        assertEquals(JsonNull, fake.requests.first().jsonObject!!["continuation"])
        assertEquals("g2", fake.requests.last().jsonObject!!["release_group_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun anAlbumTheArtistDoesntListHasNoEditions() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-associations/a1/discography" to FakeServer.Answer.Json(
                    200,
                    discography(listOf(Triple("g1", "Other", "album")))
                )
            )
        )
        assertTrue(editions(fake).options(forTitle = "Album", anchor = anchor).isEmpty())

        val off = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/artist-associations/a1/discography" to FakeServer.Answer.Json(
                    200,
                    """{"status":"disabled"}"""
                )
            )
        )
        val thrown = runCatching { editions(off).options(forTitle = "Album", anchor = anchor) }.exceptionOrNull()
        assertEquals(EditionOption.Unavailable("Track details from plugins are off in your settings."), thrown)
    }

    @Test
    fun anEditionIsComparedBeforeItIsSaved() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/albums/rel1/edition-track-list" to FakeServer.Answer.Json(200, list())))
        val album = (editions(fake).preview(deluxe, release = "rel1", anchor = anchor) as EditionRead.Available).album
        assertEquals("1 of 4 in your library", album.summary)
        assertEquals(
            mapOf("recording_id" to "r1", "association_id" to "a1", "release_group_id" to "g1", "edition_id" to "e1"),
            fake.requests.first().json
        )
    }

    @Test
    fun choosingAnEditionSavesItOnceWithTheRevision() = runTest {
        val request = UUID.fromString("11111111-2222-4333-8444-555555555555")
        val fake = FakeServer(
            routes = mapOf(
                "PUT /api/v1/albums/rel1/edition" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"11111111-2222-4333-8444-555555555555","release_id":"rel1","revision":4,"edition":{"recording_id":"r1","association_id":"a1","release_group_id":"g1","edition_id":"e1"}}"""
                )
            )
        )
        val savedRevision = editions(fake).choose(deluxe, release = "rel1", anchor = anchor, revision = 3, request = request)
        assertEquals(4, savedRevision)
        val body = fake.requests.first().jsonObject!!
        assertEquals("11111111-2222-4333-8444-555555555555", body["request_id"]?.jsonPrimitive?.content)
        assertEquals(3, body["expected_revision"]?.jsonPrimitive?.int)
        assertEquals("e1", body["edition_id"]?.jsonPrimitive?.content)

        val stale = FakeServer(routes = mapOf("PUT /api/v1/albums/rel1/edition" to FakeServer.Answer.Json(409, """{"error":"changed"}""")))
        val thrown = runCatching {
            editions(stale).choose(deluxe, release = "rel1", anchor = anchor, revision = 3, request = request)
        }.exceptionOrNull()
        assertEquals(EditionOption.Changed(), thrown)
    }

    @Test
    fun forgettingAnEditionClearsIt() = runTest {
        val request = UUID.fromString("11111111-2222-4333-8444-555555555555")
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/albums/rel1/edition/clear" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"11111111-2222-4333-8444-555555555555","release_id":"rel1","revision":5,"edition":null}"""
                )
            )
        )
        assertEquals(5, editions(fake).forget(release = "rel1", revision = 4, request = request))
        assertEquals(4, fake.requests.first().jsonObject!!["expected_revision"]?.jsonPrimitive?.int)
    }
}
