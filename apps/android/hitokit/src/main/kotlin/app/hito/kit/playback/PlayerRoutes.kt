package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.catalog.Playlist
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.Track
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

sealed interface PlayerRoute {
    data class ArtistRoute(val artist: Artist) : PlayerRoute
    data class ArtistGroupRoute(val group: ArtistGroup) : PlayerRoute
    data class AlbumRoute(val album: Album) : PlayerRoute
    data class PlaylistRoute(val playlist: Playlist) : PlayerRoute

    val title: String
        get() = when (this) {
            is ArtistRoute -> artist.name
            is ArtistGroupRoute -> group.name
            is AlbumRoute -> album.title
            is PlaylistRoute -> playlist.name
        }

    val kind: String
        get() = when (this) {
            is ArtistRoute -> "artist"
            is ArtistGroupRoute -> "artist_group"
            is AlbumRoute -> "album"
            is PlaylistRoute -> "playlist"
        }
}

data class PlayerRoutes(
    val artists: List<PlayerRoute>,
    val album: PlayerRoute?,
    val playingFrom: PlayerRoute?,
    val needsIdentity: Boolean
) {
    constructor(
        track: Track,
        playlist: Playlist? = null,
        identity: ArtistGroup? = null
    ) : this(
        artists = buildArtists(track, identity),
        album = buildAlbum(track),
        playingFrom = playlist?.let { PlayerRoute.PlaylistRoute(it) } ?: buildAlbum(track),
        needsIdentity = buildArtists(track, identity).isEmpty() && !track.id.startsWith(Track.UNLINKED)
    )

    companion object {
        private fun buildArtists(track: Track, identity: ArtistGroup?): List<PlayerRoute> {
            val seen = HashSet<String>()
            val credited = (track.credits ?: emptyList()).filter { seen.add(it.id) }
            val library: List<PlayerRoute> = when {
                credited.isNotEmpty() -> credited.map {
                    PlayerRoute.ArtistRoute(Artist(id = it.id, name = it.name, trackCount = 0, albumCount = 0))
                }
                track.artistId != null -> listOf(
                    PlayerRoute.ArtistRoute(Artist(id = track.artistId!!, name = track.artist, trackCount = 0, albumCount = 0))
                )
                else -> emptyList()
            }
            return if (library.isEmpty()) {
                identity?.let { listOf(PlayerRoute.ArtistGroupRoute(it)) } ?: emptyList()
            } else {
                library
            }
        }

        private fun buildAlbum(track: Track): PlayerRoute? =
            track.releaseId?.let { id ->
                PlayerRoute.AlbumRoute(
                    Album(
                        id = id,
                        title = track.album ?: track.title,
                        artist = track.artist,
                        trackCount = 0,
                        year = null,
                        durationMs = null
                    )
                )
            }
    }
}

class ArtistIdentity(
    private val api: HitoAPI
) {
    @Serializable
    private data class StateWire(
        val status: String,
        @SerialName("group_id") val groupId: String? = null,
        @SerialName("association_id") val associationId: String? = null
    )

    @Serializable
    private data class ChoiceWire(
        val state: StateWire
    )

    suspend fun group(forTrack: Track): ArtistGroup? {
        val choice = api.get<ChoiceWire>(listOf("api", "v1", "recordings", forTrack.id, "artist-identity"))
        val state = choice.state
        if (state.status != "selected") return null
        val group = state.groupId ?: return null
        val association = state.associationId ?: return null
        return ArtistGroup(
            id = group,
            name = forTrack.artist,
            recordingId = forTrack.id,
            associationId = association,
            recordingCount = 0,
            releaseCount = 0
        )
    }
}
