package app.hito.kit.library

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchScopeTests {
    @Test
    fun anExactArtistNameWinsEvenOverTracks() {
        assertEquals(
            SearchScope.Top.ARTIST,
            SearchScope.topKind(query = "  Beyoncé ", tracks = 3, albums = 1, artistNames = listOf("Other", "beyonce"))
        )
    }

    @Test
    fun otherwiseTracksThenAlbumsThenAnyArtistLead() {
        assertEquals(
            SearchScope.Top.TRACK,
            SearchScope.topKind(query = "fix", tracks = 2, albums = 1, artistNames = listOf("Fixture Band"))
        )
        assertEquals(
            SearchScope.Top.ALBUM,
            SearchScope.topKind(query = "fix", tracks = 0, albums = 1, artistNames = listOf("Fixture Band"))
        )
        assertEquals(
            SearchScope.Top.ARTIST,
            SearchScope.topKind(query = "fix", tracks = 0, albums = 0, artistNames = listOf("Fixture Band"))
        )
        assertEquals(
            null,
            SearchScope.topKind(query = "fix", tracks = 0, albums = 0, artistNames = emptyList())
        )
    }

    @Test
    fun scopesReadLikeTheWebFilters() {
        assertEquals(listOf("All", "Tracks", "Albums", "Artists"), SearchScope.entries.map { it.label })
        assertEquals(8, SearchScope.TRACK_PREVIEW)
    }
}
