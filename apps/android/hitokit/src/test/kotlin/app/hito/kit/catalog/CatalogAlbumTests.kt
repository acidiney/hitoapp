package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Track
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogAlbumTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val anchor = CatalogAnchor(recordingId = "r1", associationId = "x1")
    private val association = "/api/v1/recordings/r1/artist-associations/x1"
    private val recording =
        """{"id":"r9","library_id":"l1","title":"Second Song","inherited_title":"Second Song","inherited_artist":"Fixture Band","artist":"Fixture Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false}"""

    private fun editions(fake: FakeServer): AlbumEditions =
        AlbumEditions(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val trackList: String
        get() =
            """{"status":"available","association_id":"x1","edition_digest":"d1","stats":{"audio_tracks":2,"total_duration_ms":400000},"edition":{"id":"e1","release_group_id":"rg1","title":"First Album","media":[{"tracks":[{"id":"o1","number":"1","kind":"audio","title":"First Song","duration_ms":200000,"recording_id":"p1"},{"id":"o2","number":"2","kind":"audio","title":"Second Song","duration_ms":200000,"recording_id":"p2"}]}]},"linked":[{"occurrence_id":"o2","recording":$recording}]}"""

    @Test
    fun aReleaseGroupListsItsEditionsWithYearAndCountry() = runTest {
        val page =
            """{"status":"available","association_id":"x1","continuation":null,"page":{"items":[{"id":"e1","title":"First Album","disambiguation":"deluxe","release_date":"1999-05-01","country":"GB"},{"id":"e2","title":"First Album","disambiguation":null,"release_date":null,"country":null}]}}"""
        val fake = FakeServer(routes = mapOf("POST $association/release-group-editions" to FakeServer.Answer.Json(200, page)))
        val read = editions(fake).editions(of = "rg1", anchor = anchor)
        assertEquals(
            listOf(
                EditionOption(id = "e1", releaseGroupId = "rg1", name = "Deluxe", detail = "1999 · GB"),
                EditionOption(id = "e2", releaseGroupId = "rg1", name = "First Album", detail = null)
            ),
            read
        )
        assertEquals("rg1", fake.requests.last().jsonObject!!["release_group_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun aCatalogEditionShowsWhichTracksAreAlreadyInTheLibrary() = runTest {
        val fake = FakeServer(routes = mapOf("POST $association/edition-track-list" to FakeServer.Answer.Json(200, trackList)))
        val option = EditionOption(id = "e1", releaseGroupId = "rg1", name = "First Album", detail = null)
        val album = (editions(fake).catalog(option, anchor = anchor) as EditionRead.Available).album
        assertEquals(listOf("First Song", "Second Song"), album.tracks.map { it.title })
        assertEquals(listOf(null, "r9"), album.tracks.map { it.owned?.id })
        assertEquals("1 of 2 in your library", album.summary)
        val body = fake.requests.last().jsonObject!!
        assertEquals("rg1", body["release_group_id"]?.jsonPrimitive?.content)
        assertEquals("e1", body["edition_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun aMissingCatalogTrackIsFoundThroughTheArtist() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST $association/edition-track-list" to FakeServer.Answer.Json(200, trackList),
                "POST $association/edition-track-audio" to FakeServer.Answer.Json(200, """{"status":"saved","recording":$recording}""")
            )
        )
        val option = EditionOption(id = "e1", releaseGroupId = "rg1", name = "First Album", detail = null)
        val album = (editions(fake).catalog(option, anchor = anchor) as EditionRead.Available).album
        val found = editions(fake).find(album.tracks[0], of = album, anchor = anchor)
        assertEquals(TrackAudio.Saved(HitoJson.decodeFromString<Track>(recording)), found)
        val body = fake.requests.last().jsonObject!!
        assertEquals("rg1", body["release_group_id"]?.jsonPrimitive?.content)
        assertEquals("e1", body["edition_id"]?.jsonPrimitive?.content)
        assertEquals("o1", body["occurrence_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun aCatalogTrackWithNoAudioSaysWhy() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST $association/edition-track-audio" to FakeServer.Answer.Json(200, """{"status":"no_providers"}"""))
        )
        val album = CompleteAlbum(
            editionName = "First Album",
            editionId = "e1",
            associationId = "x1",
            releaseGroupId = "rg1",
            tracks = emptyList(),
            adoption = null
        )
        val track = EditionTrack(
            id = "o1",
            number = "1",
            title = "First Song",
            durationMs = null,
            providerRecording = null,
            owned = null,
            attached = false
        )
        assertEquals(
            TrackAudio.Missing("No connected plugin can find audio"),
            editions(fake).find(track, of = album, anchor = anchor)
        )
    }
}
