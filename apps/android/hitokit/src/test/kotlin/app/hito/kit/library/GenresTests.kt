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

class GenresTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val release =
        """{"id":"a1","library_id":"l1","title":"Owned Album","artist":"Owned Band","artist_id":null,"track_count":2,"duration_ms":500000,"inferred_artist":null,"year":null}"""
    private val recording =
        """{"id":"r1","library_id":"l1","title":"Owned Song","inherited_title":"Owned Song","inherited_artist":"Owned Band","artist":"Owned Band","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false,"album":"Owned Album","release_id":"a1"}"""

    private fun genres(fake: FakeServer): Genres =
        Genres(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun genresYouOwnListInTheWebsWords() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/genres" to FakeServer.Answer.Json(
                    200,
                    """[{"key":"r&b soul","label":"r&b soul","track_count":3},{"key":"hip-hop","label":"hip-hop","track_count":1},{"key":"Kizomba","label":"Kizomba","track_count":1200}]"""
                )
            )
        )
        val list = genres(fake).list()
        assertEquals(listOf("R&B Soul", "Hip-Hop", "Kizomba"), list.map { it.title })
        assertEquals(listOf("3 tracks", "1 track", "1,000+ tracks"), list.map { it.count })
    }

    @Test
    fun aGenrePageAsksForItsKeyAndCarriesAlbumsAndTracks() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/genres/detail" to FakeServer.Answer.Json(
                    200,
                    """{"genre":{"key":"r&b soul","label":"r&b soul","track_count":5},"albums":[$release],"tracks":[$recording]}"""
                )
            )
        )
        val detail = genres(fake).detail("r&b soul")
        assertEquals("key=r%26b%20soul", fake.requests.first().query)
        assertEquals("R&B Soul", detail.genre.title)
        assertEquals(listOf("a1"), detail.albums.map { it.id })
        assertEquals(listOf("r1"), detail.tracks.map { it.id })
        assertFalse(detail.mayHaveMore)
    }

    @Test
    fun genreTracksPageWithTheServersCursor() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/genres/tracks" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(200, """{"items":[$recording],"next_after":"c1"}"""),
                        FakeServer.Answer.Json(200, """{"items":[],"next_after":null}""")
                    )
                )
            )
        )
        val first = genres(fake).tracks("r&b soul", after = null)
        assertEquals(listOf("r1"), first.items.map { it.id })
        assertEquals("c1", first.next)
        val last = genres(fake).tracks("r&b soul", after = "c1")
        assertTrue(last.items.isEmpty())
        assertNull(last.next)
        assertEquals(
            listOf("key=r%26b%20soul&limit=100", "key=r%26b%20soul&limit=100&after=c1"),
            fake.requests.map { it.query }
        )
    }

    @Test
    fun loadingPastThePreviewKeepsPagingUntilThereIsMoreThanThePreviewShowed() = runTest {
        val second = recording.replace(""""id":"r1"""", """"id":"r2"""")
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/genres/tracks" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(200, """{"items":[$recording],"next_after":"c1"}"""),
                        FakeServer.Answer.Json(200, """{"items":[$recording,$second],"next_after":"c2"}""")
                    )
                )
            )
        )
        val page = genres(fake).tracks("r&b soul", after = null, past = 1)
        assertEquals(listOf("r1", "r2"), page.items.map { it.id })
        assertEquals("c2", page.next)
        assertEquals(
            listOf("key=r%26b%20soul&limit=100", "key=r%26b%20soul&limit=100&after=c1"),
            fake.requests.map { it.query }
        )
    }

    @Test
    fun loadingPastThePreviewStopsWhenTheServerHasNoMore() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/genres/tracks" to FakeServer.Answer.Json(
                    200,
                    """{"items":[$recording],"next_after":null}"""
                )
            )
        )
        val page = genres(fake).tracks("r&b soul", after = null, past = 1)
        assertEquals(listOf("r1"), page.items.map { it.id })
        assertNull(page.next)
        assertEquals(1, fake.requests.size)
    }
}
