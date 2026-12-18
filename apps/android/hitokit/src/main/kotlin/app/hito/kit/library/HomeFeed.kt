package app.hito.kit.library

import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.Playlist
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class UnheardAlbum(
    val id: String,
    val title: String,
    val artist: String?,
    val played: Int,
    val remaining: Int,
    val tracks: List<Track>
) {
    val album: Album
        get() = Album(
            id = id,
            title = title,
            artist = artist,
            trackCount = played + remaining,
            year = null,
            durationMs = null
        )

    val headline: String
        get() = "$remaining more ${if (remaining == 1) "track" else "tracks"} from $title"

    val reason: String
        get() = "You played $played ${if (played == 1) "track" else "tracks"} from this album. These are the ones you haven't heard yet."
}

sealed interface QuickTile {
    data class AlbumTile(val album: Album) : QuickTile
    data class Liked(val count: Int) : QuickTile
    data class PlaylistTile(val playlist: Playlist) : QuickTile

    val id: String
        get() = when (this) {
            is AlbumTile -> "album-${album.id}"
            is Liked -> "liked"
            is PlaylistTile -> "playlist-${playlist.id}"
        }

    val title: String
        get() = when (this) {
            is AlbumTile -> album.title
            is Liked -> "Liked tracks"
            is PlaylistTile -> playlist.name
        }

    companion object {
        fun mixed(albums: List<Album>, playlists: List<Playlist>, liked: Int? = 0): List<QuickTile> {
            val tiles = mutableListOf<QuickTile>()
            albums.take(3).forEach { tiles.add(AlbumTile(it)) }
            if (liked != null) {
                tiles.add(Liked(liked))
            }
            playlists.forEach { tiles.add(PlaylistTile(it)) }
            albums.drop(3).forEach { tiles.add(AlbumTile(it)) }
            return tiles.take(6)
        }
    }
}

data class HomeSummary(
    val hasMusic: Boolean = true,
    val likedCount: Int,
    val recentAlbums: List<Album>,
    val unheard: List<UnheardAlbum>
) {
    fun tiles(playlists: List<Playlist>): List<QuickTile> =
        QuickTile.mixed(
            albums = recentAlbums,
            playlists = playlists,
            liked = if (likedCount > 0) likedCount else null
        )

    fun isEmpty(playlists: List<Playlist>): Boolean =
        !hasMusic && tiles(playlists).isEmpty()
}

class HomeFeed(private val api: HitoAPI) {
    @Serializable
    internal data class Recent(
        val id: String,
        val title: String,
        val artist: String? = null,
        @SerialName("inferred_artist") val inferredArtist: Album.Inferred? = null
    ) {
        val credit: String?
            get() = Album.own(artist) ?: Album.credit(inferredArtist)
    }

    @Serializable
    internal data class Unheard(
        @SerialName("release_id") val releaseId: String,
        val title: String,
        val artist: String? = null,
        @SerialName("inferred_artist") val inferredArtist: Album.Inferred? = null,
        val played: Int,
        val remaining: Int,
        val tracks: List<Track>
    ) {
        val credit: String?
            get() = Album.own(artist) ?: Album.credit(inferredArtist)
    }

    @Serializable
    internal data class Body(
        @SerialName("has_music") val hasMusic: Boolean,
        @SerialName("liked_count") val likedCount: Int,
        @SerialName("recent_albums") val recentAlbums: List<Recent>,
        val unheard: List<Unheard>
    )

    suspend fun load(): HomeSummary? {
        val body = try {
            api.get<Body>(listOf("api", "v1", "home"))
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) return null
            throw error
        }
        return HomeSummary(
            hasMusic = body.hasMusic,
            likedCount = body.likedCount,
            recentAlbums = body.recentAlbums.map {
                Album(
                    id = it.id,
                    title = it.title,
                    artist = it.credit,
                    trackCount = 0,
                    year = null,
                    durationMs = null
                )
            },
            unheard = body.unheard.map {
                UnheardAlbum(
                    id = it.releaseId,
                    title = it.title,
                    artist = it.credit,
                    played = it.played,
                    remaining = it.remaining,
                    tracks = it.tracks
                )
            }
        )
    }
}
