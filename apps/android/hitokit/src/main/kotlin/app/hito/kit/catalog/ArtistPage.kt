package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Album
import app.hito.kit.library.Track
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class ArtistPage(private val api: HitoAPI) {
    data class Detail(
        val id: String,
        val name: String,
        val stats: String,
        val tracks: List<Track>,
        val tracksTotal: Int,
        val albums: List<Album>,
        val appearances: List<Track>
    )

    @Serializable
    internal data class Wire(
        val artist: Head,
        val recordings: Slice<Track>,
        val releases: Slice<Album>,
        @SerialName("featured_recordings") val featuredRecordings: Slice<Track>? = null
    ) {
        @Serializable
        data class Head(
            val id: String,
            val name: String,
            @SerialName("recording_count") val recordingCount: Int,
            @SerialName("release_count") val releaseCount: Int,
            @SerialName("featured_recording_count") val featuredRecordingCount: Int? = null
        )

        @Serializable
        data class Slice<Item>(
            val items: List<Item>,
            val total: Int
        )
    }

    suspend fun load(artist: String): Detail {
        val wire = api.get<Wire>(listOf("api", "v1", "artists", artist))
        return Detail(
            id = wire.artist.id,
            name = wire.artist.name,
            stats = counts(
                tracks = wire.artist.recordingCount,
                albums = wire.artist.releaseCount,
                featured = wire.artist.featuredRecordingCount ?: 0
            ),
            tracks = wire.recordings.items,
            tracksTotal = wire.recordings.total,
            albums = wire.releases.items,
            appearances = wire.featuredRecordings?.items ?: emptyList()
        )
    }

    companion object {
        fun counts(tracks: Int, albums: Int, featured: Int): String {
            fun count(value: Int, one: String, many: String): String =
                "$value ${if (value == 1) one else many}"
            val parts = listOfNotNull(
                if (tracks > 0) count(tracks, "track", "tracks") else null,
                if (albums > 0) count(albums, "album", "albums") + " in your library" else null,
                if (featured > 0) count(featured, "appearance", "appearances") else null
            )
            return if (parts.isEmpty()) "0 tracks" else parts.joinToString(" · ")
        }
    }
}
