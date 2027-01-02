package app.hito.kit.library

import app.hito.kit.playback.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentSearchesTests {
    private fun track(id: String, title: String = "Song"): RecentSearches.Item = RecentSearches.Item.of(
        Track(
            id = id,
            title = title,
            artist = "Shore",
            durationMs = 1000,
            available = true,
            playsFromServices = false,
            liked = false
        )
    )

    private val album = RecentSearches.Item.of(Album(id = "a1", title = "Tide", artist = "Shore", trackCount = 3))
    private val artist = RecentSearches.Item.of(Artist(id = "a1", name = "Shore", trackCount = 3, albumCount = 1))

    @Test
    fun theLatestChoiceLeadsAndIsKeptOnce() {
        val recent = RecentSearches()
            .remembering(track("t1", "Morning"))
            .remembering(album)
            .remembering(artist)
            .remembering(track("t1", "Morning, renamed"))
        assertEquals(listOf("Morning, renamed", "Shore", "Tide"), recent.items.map { it.title })
        assertEquals(listOf("Track · Shore", "Artist", "Album · Shore"), recent.items.map { it.detail })
    }

    @Test
    fun oneChoiceCanBeForgottenAndTheListIsBounded() {
        val recent = (0 until RecentSearches.LIMIT + 3).fold(RecentSearches()) { list, index ->
            list.remembering(track("t$index"))
        }
        assertEquals(RecentSearches.LIMIT, recent.items.size)
        assertEquals("t${RecentSearches.LIMIT + 2}", recent.items.first().target)
        assertEquals("t${RecentSearches.LIMIT + 1}", recent.forgetting(recent.items.first()).items.first().target)
    }

    @Test
    fun albumsAndArtistsOpenTheirPageAndTracksDoNot() {
        assertEquals("Tide", album.route?.title)
        assertEquals("Shore", artist.route?.title)
        assertNull(track("t1").route)
    }

    @Test
    fun recentSearchesBelongToOneAccount() {
        val store = InMemoryKeyValueStore()
        val recent = RecentSearches().remembering(track("t1")).remembering(artist)
        recent.save(store, account = "a1")
        assertEquals(recent, RecentSearches.load(store, account = "a1"))
        assertTrue(RecentSearches.load(store, account = "a2").items.isEmpty())
        RecentSearches.clear(store, account = "a1")
        assertTrue(RecentSearches.load(store, account = "a1").items.isEmpty())
    }

    @Test
    fun anUnreadableListIsIgnored() {
        val store = InMemoryKeyValueStore()
        store.putString("app.hito.recent-searches.a1", "not a list")
        assertTrue(RecentSearches.load(store, account = "a1").items.isEmpty())
    }
}
