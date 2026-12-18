package app.hito.kit.library

import app.hito.kit.catalog.Playlist

enum class ItemAction {
    PLAY,
    SHUFFLE,
    PLAY_NEXT,
    START_RADIO,
    OPEN,
    DETAILS,
    FIND_AUDIO,
    FIX_SOURCE,
    LIKE,
    UNLIKE,
    CHOOSE_ARTIST,
    EDIT,
    MOVE_UP,
    MOVE_DOWN,
    SELECT,
    RETRY_ARTWORK,
    REMOVE_FROM_QUEUE,
    REMOVE_FROM_PLAYLIST,
    DELETE;

    val title: String
        get() = when (this) {
            PLAY -> "Play"
            SHUFFLE -> "Shuffle"
            PLAY_NEXT -> "Play next"
            START_RADIO -> "Start radio"
            OPEN -> "Open"
            DETAILS -> "Track details"
            FIND_AUDIO -> "Find audio"
            FIX_SOURCE -> "Fix source"
            LIKE -> "Like"
            UNLIKE -> "Remove from Liked tracks"
            CHOOSE_ARTIST -> "Choose the artist"
            EDIT -> "Edit playlist"
            MOVE_UP -> "Move up"
            MOVE_DOWN -> "Move down"
            SELECT -> "Select"
            RETRY_ARTWORK -> "Retry artwork"
            REMOVE_FROM_QUEUE -> "Remove from queue"
            REMOVE_FROM_PLAYLIST -> "Remove from playlist"
            DELETE -> "Delete playlist"
        }

    val isDestructive: Boolean
        get() = when (this) {
            REMOVE_FROM_QUEUE, REMOVE_FROM_PLAYLIST, DELETE -> true
            else -> false
        }
}

object ItemMenu {
    fun track(track: Track, liked: Boolean?, artworkMissing: Boolean): List<ItemAction> {
        val actions = mutableListOf(ItemAction.PLAY_NEXT, ItemAction.DETAILS)
        if (!track.id.startsWith(Track.UNLINKED)) {
            actions.add(if (track.isPlayable) ItemAction.FIX_SOURCE else ItemAction.FIND_AUDIO)
        }
        if (liked != null) {
            actions.add(if (liked) ItemAction.UNLIKE else ItemAction.LIKE)
        }
        if (artworkMissing) {
            actions.add(ItemAction.RETRY_ARTWORK)
        }
        return actions
    }

    fun album(artworkMissing: Boolean): List<ItemAction> =
        listOf(ItemAction.PLAY, ItemAction.PLAY_NEXT, ItemAction.CHOOSE_ARTIST) +
            if (artworkMissing) listOf(ItemAction.RETRY_ARTWORK) else emptyList()

    fun playlist(playlist: Playlist, ready: Int?, artworkMissing: Boolean): List<ItemAction> {
        val actions = if (ready == 0) mutableListOf() else mutableListOf(ItemAction.PLAY, ItemAction.PLAY_NEXT)
        if (playlist.kind == Playlist.Kind.LOCAL) {
            actions.add(ItemAction.EDIT)
        }
        if (artworkMissing) {
            actions.add(ItemAction.RETRY_ARTWORK)
        }
        actions.add(ItemAction.DELETE)
        return actions
    }

    val collection: List<ItemAction> = listOf(ItemAction.PLAY, ItemAction.SHUFFLE)

    val radio: List<ItemAction> = listOf(ItemAction.START_RADIO)

    val featured: List<ItemAction> = listOf(ItemAction.PLAY, ItemAction.OPEN)

    val queued: List<ItemAction> = listOf(ItemAction.MOVE_UP, ItemAction.MOVE_DOWN, ItemAction.REMOVE_FROM_QUEUE)
}
