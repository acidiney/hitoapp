package app.hito.kit.library

import app.hito.kit.playback.KeyValueStore
import app.hito.kit.playback.PlayerRoute
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

data class RecentSearches(val items: List<Item> = emptyList()) {
    @Serializable
    data class Item(
        val kind: Kind,
        val target: String,
        val title: String,
        val artist: String? = null
    ) {
        @Serializable
        enum class Kind(val label: String) {
            @SerialName("track")
            TRACK("Track"),

            @SerialName("album")
            ALBUM("Album"),

            @SerialName("artist")
            ARTIST("Artist")
        }

        val id: String
            get() = "${kind.name}:$target"

        val detail: String
            get() = listOfNotNull(kind.label, artist?.takeIf { it.isNotEmpty() }).joinToString(" · ")

        val route: PlayerRoute?
            get() = when (kind) {
                Kind.TRACK -> null
                Kind.ALBUM -> PlayerRoute.AlbumRoute(Album(id = target, title = title, artist = artist, trackCount = 0))
                Kind.ARTIST -> PlayerRoute.ArtistRoute(Artist(id = target, name = title, trackCount = 0, albumCount = 0))
            }

        val artworkPath: List<String>?
            get() = when (kind) {
                Kind.TRACK -> listOf("api", "v1", "recordings", target, "artwork")
                Kind.ALBUM -> listOf("api", "v1", "releases", target, "artwork")
                Kind.ARTIST -> null
            }

        companion object {
            fun of(track: Track): Item = Item(Kind.TRACK, track.id, track.title, track.artist)

            fun of(album: Album): Item = Item(Kind.ALBUM, album.id, album.title, album.credit)

            fun of(artist: Artist): Item = Item(Kind.ARTIST, artist.id, artist.name)
        }
    }

    fun remembering(item: Item): RecentSearches =
        RecentSearches((listOf(item) + items.filter { it.id != item.id }).take(LIMIT))

    fun forgetting(item: Item): RecentSearches = RecentSearches(items.filter { it.id != item.id })

    fun save(store: KeyValueStore, account: String) {
        store.putString(key(account), json.encodeToString(ListSerializer(Item.serializer()), items))
    }

    companion object {
        const val LIMIT: Int = 20
        private val json: Json = Json { ignoreUnknownKeys = true }

        private fun key(account: String): String = "app.hito.recent-searches.$account"

        fun load(store: KeyValueStore, account: String): RecentSearches {
            val stored = store.getString(key(account)) ?: return RecentSearches()
            val items = runCatching { json.decodeFromString(ListSerializer(Item.serializer()), stored) }.getOrNull()
            return RecentSearches(items.orEmpty().take(LIMIT))
        }

        fun clear(store: KeyValueStore, account: String) {
            store.remove(key(account))
        }
    }
}
