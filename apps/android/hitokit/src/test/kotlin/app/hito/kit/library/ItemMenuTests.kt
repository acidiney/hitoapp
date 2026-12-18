package app.hito.kit.library

import app.hito.kit.catalog.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemMenuTests {
    private fun track(id: String = "r1", available: Boolean = true): Track = Track(
        id = id,
        title = "Song",
        artist = "Band",
        album = null,
        releaseId = null,
        durationMs = 1000,
        available = available,
        playsFromServices = false,
        liked = false
    )

    private fun titles(actions: List<ItemAction>): List<String> = actions.map { it.title }

    @Test
    fun aTrackOffersItsActionsInOrder() {
        val actions = ItemMenu.track(track(), liked = false, artworkMissing = false)
        assertEquals(listOf("Play next", "Track details", "Fix source", "Like"), titles(actions))
    }

    @Test
    fun aLikedTrackOffersRemovingTheLikeInTheSamePlace() {
        val unliked = ItemMenu.track(track(), liked = false, artworkMissing = false)
        val liked = ItemMenu.track(track(), liked = true, artworkMissing = false)
        assertEquals(unliked.indexOf(ItemAction.LIKE), liked.indexOf(ItemAction.UNLIKE))
        assertEquals("Remove from Liked tracks", ItemAction.UNLIKE.title)
        assertFalse(ItemAction.LIKE in liked)
    }

    @Test
    fun aTrackWithoutAPlayerOffersNoLike() {
        val actions = ItemMenu.track(track(), liked = null, artworkMissing = false)
        assertFalse(ItemAction.LIKE in actions || ItemAction.UNLIKE in actions)
    }

    @Test
    fun theSourceActionFollowsWhetherTheTrackPlays() {
        assertTrue(ItemAction.FIND_AUDIO in ItemMenu.track(track(available = false), liked = null, artworkMissing = false))
        assertTrue(ItemAction.FIX_SOURCE in ItemMenu.track(track(available = true), liked = null, artworkMissing = false))
        val unlinked = ItemMenu.track(track("entry:9", available = false), liked = null, artworkMissing = false)
        assertFalse(ItemAction.FIND_AUDIO in unlinked || ItemAction.FIX_SOURCE in unlinked)
    }

    @Test
    fun missingArtworkCanBeRetriedFromEveryKind() {
        val playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL)
        assertEquals(ItemAction.RETRY_ARTWORK, ItemMenu.track(track(), liked = null, artworkMissing = true).last())
        assertEquals(ItemAction.RETRY_ARTWORK, ItemMenu.album(artworkMissing = true).last())
        assertTrue(ItemAction.RETRY_ARTWORK in ItemMenu.playlist(playlist, ready = 1, artworkMissing = true))
        assertFalse(ItemAction.RETRY_ARTWORK in ItemMenu.album(artworkMissing = false))
    }

    @Test
    fun anAlbumOffersPlayingAndChoosingTheArtist() {
        assertEquals(listOf("Play", "Play next", "Choose the artist"), titles(ItemMenu.album(artworkMissing = false)))
    }

    @Test
    fun aLocalPlaylistCanBeEditedAndDeleted() {
        val playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL)
        assertEquals(
            listOf("Play", "Play next", "Edit playlist", "Delete playlist"),
            titles(ItemMenu.playlist(playlist, ready = 3, artworkMissing = false))
        )
    }

    @Test
    fun aFollowedPlaylistCanBeDeletedButNotEdited() {
        val playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.FOLLOWED)
        assertEquals(
            listOf("Play", "Play next", "Delete playlist"),
            titles(ItemMenu.playlist(playlist, ready = 3, artworkMissing = false))
        )
    }

    @Test
    fun aPlaylistWithNothingReadyOffersNoPlaying() {
        val playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL)
        val actions = ItemMenu.playlist(playlist, ready = 0, artworkMissing = false)
        assertFalse(ItemAction.PLAY in actions || ItemAction.PLAY_NEXT in actions)
    }

    @Test
    fun aPlaylistNotOpenedYetOffersPlaying() {
        val playlist = Playlist(id = "p1", name = "Mix", kind = Playlist.Kind.LOCAL)
        assertEquals(
            listOf(ItemAction.PLAY, ItemAction.PLAY_NEXT),
            ItemMenu.playlist(playlist, ready = null, artworkMissing = false).take(2)
        )
    }

    @Test
    fun artistsAndListsPlayOrShuffle() {
        assertEquals(listOf("Play", "Shuffle"), titles(ItemMenu.collection))
    }

    @Test
    fun discoverOffersRadiosAndFeaturedPlaylists() {
        assertEquals(listOf("Start radio"), titles(ItemMenu.radio))
        assertEquals(listOf("Play", "Open"), titles(ItemMenu.featured))
    }

    @Test
    fun aQueuedTrackMovesOrLeaves() {
        assertEquals(listOf("Move up", "Move down", "Remove from queue"), titles(ItemMenu.queued))
    }

    @Test
    fun onlyRemovingAndDeletingAreDestructive() {
        val destructive = ItemAction.entries.filter { it.isDestructive }.toSet()
        assertEquals(setOf(ItemAction.REMOVE_FROM_QUEUE, ItemAction.REMOVE_FROM_PLAYLIST, ItemAction.DELETE), destructive)
    }
}
