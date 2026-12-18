package app.hito.kit.library

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import app.hito.kit.catalog.PlaylistLink
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

data class RadioArtist(
    val id: String,
    val name: String,
    val tracks: Int,
    val recording: String? = null
) {
    val artworkPath: List<String>?
        get() = recording?.let { listOf("api", "v1", "recordings", it, "artwork") }
}

data class ArtistRadio(
    val artist: String,
    val similar: Int,
    val tracks: List<Track>
) {
    val reach: String
        get() {
            val own = tracks.count { it.artist == artist }
            val count = if (own > 0) own else tracks.size
            val ready = "$count ready ${if (count == 1) "track" else "tracks"}"
            if (similar == 0) return "Starts with $ready of $artist."
            return "Starts with $ready, then $similar nearby ${if (similar == 1) "artist" else "artists"} in your library."
        }

    val playing: String
        get() {
            if (similar == 0) return "Playing a mix of $artist from your library."
            return "Playing a mix of $artist and $similar similar ${if (similar == 1) "artist" else "artists"} from your library."
        }

    companion object {
        fun nothingPlayable(artist: String): String =
            "Nothing playable from $artist is in your library right now."
    }
}

data class FeaturedItem(
    val id: String,
    val title: String,
    val detail: String,
    val installation: String,
    val revision: Int,
    val reference: String,
    val playlist: String?
)

sealed interface FeaturedShelf {
    data class Available(val items: List<FeaturedItem>) : FeaturedShelf
    data object Off : FeaturedShelf
}

data class RadioArtists(
    val items: List<RadioArtist>,
    val complete: Boolean
) {
    val heroLabel: String
        get() = if (complete) {
            "Radio · because you own the most of this artist"
        } else {
            "Radio · from an artist in your library"
        }
}

class Discovery(private val api: HitoAPI) {
    @Serializable
    internal data class Name(
        val value: String,
        @SerialName("recording_id") val recordingId: String? = null
    )

    @Serializable
    internal data class Group(
        val id: String,
        val name: Name,
        @SerialName("recording_count") val recordingCount: Int
    )

    @Serializable
    internal data class Groups(
        val items: List<Group>,
        val total: Int
    )

    @Serializable
    internal data class Radio(
        val artist: String,
        @SerialName("similar_artists") val similarArtists: Int,
        val tracks: List<Track>
    )

    @Serializable
    internal data class Entry(
        @SerialName("installation_id") val installationId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        val provider: String,
        val id: String,
        val title: String,
        val subtitle: String? = null,
        val reference: String,
        @SerialName("existing_playlist_id") val existingPlaylistId: String? = null
    )

    @Serializable
    internal data class Shelf(
        val status: String,
        val items: List<Entry>? = null
    )

    @Serializable
    internal data class Open(
        @SerialName("request_id") val requestId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        @SerialName("playlist_reference") val playlistReference: String
    )

    @Serializable
    internal data class Opened(
        @SerialName("request_id") val requestId: String,
        @SerialName("playlist_id") val playlistId: String
    )

    suspend fun artists(): RadioArtists {
        val page = api.get<Groups>(
            listOf("api", "v1", "artist-identity-groups"),
            listOf(QueryParam("limit", "24"))
        )
        val items = page.items
            .map { RadioArtist(id = it.id, name = it.name.value, tracks = it.recordingCount, recording = it.name.recordingId) }
            .sortedByDescending { it.tracks }
        return RadioArtists(items = items, complete = page.total <= page.items.size)
    }

    suspend fun radio(id: String): ArtistRadio {
        val radio = api.postEmpty<Radio>(listOf("api", "v1", "artist-identity-groups", id, "radio"))
        return ArtistRadio(artist = radio.artist, similar = radio.similarArtists, tracks = radio.tracks)
    }

    suspend fun featured(): FeaturedShelf {
        val shelf = api.get<Shelf>(listOf("api", "v1", "discover", "featured"))
        val items = shelf.items
        if (shelf.status != "available" || items == null) return FeaturedShelf.Off
        return FeaturedShelf.Available(
            items.map { entry ->
                FeaturedItem(
                    id = entry.id,
                    title = entry.title,
                    detail = listOfNotNull(entry.subtitle, entry.provider)
                        .filter { it.isNotEmpty() }
                        .joinToString(" · "),
                    installation = entry.installationId,
                    revision = entry.installationRevision,
                    reference = entry.reference,
                    playlist = entry.existingPlaylistId
                )
            }
        )
    }

    suspend fun open(item: FeaturedItem, request: UUID = UUID.randomUUID()): String {
        item.playlist?.let { return it }
        val id = request.toString().lowercase()
        val opened = api.post<Open, Opened>(
            listOf("api", "v1", "plugins", item.installation, "playlists", "open"),
            Open(
                requestId = id,
                installationRevision = item.revision,
                playlistReference = item.reference
            )
        )
        if (opened.requestId.lowercase() != id) throw PlaylistLink.Problem()
        return opened.playlistId
    }
}
