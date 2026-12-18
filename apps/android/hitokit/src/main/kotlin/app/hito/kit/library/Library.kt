package app.hito.kit.library

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.Page
import app.hito.kit.api.QueryParam
import app.hito.kit.catalog.CatalogAnchor
import app.hito.kit.catalog.SavedEdition
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("release_id") val releaseId: String? = null,
    @SerialName("duration_ms") val durationMs: Int,
    val available: Boolean,
    @SerialName("plays_from_services") val playsFromServices: Boolean,
    val liked: Boolean,
    @SerialName("track_number") val trackNumber: Int? = null,
    @SerialName("artist_id") val artistId: String? = null,
    @SerialName("credited_artists") val credits: List<Credit>? = null
) {
    @Serializable
    data class Credit(
        val id: String,
        val name: String
    )

    val isPlayable: Boolean
        get() = available || playsFromServices

    val canFind: Boolean
        get() = !isPlayable && !id.startsWith(UNLINKED)

    val sourceAction: String?
        get() = when {
            id.startsWith(UNLINKED) -> null
            isPlayable -> "Fix source"
            else -> "Find audio"
        }

    val artworkPath: List<String>
        get() = listOf("api", "v1", "recordings", id, "artwork")

    companion object {
        const val UNLINKED: String = "entry:"
    }
}

@Serializable(with = AlbumSerializer::class)
data class Album(
    val id: String,
    val title: String,
    val artist: String? = null,
    val trackCount: Int,
    val year: Int? = null,
    val durationMs: Int? = null,
    val credit: String? = own(artist)
) {
    val artworkPath: List<String>
        get() = listOf("api", "v1", "releases", id, "artwork")

    @Serializable
    internal data class Inferred(
        val kind: String,
        val name: String? = null
    )

    companion object {
        internal fun own(artist: String?): String? {
            val trimmed = artist?.trim { it.isWhitespace() }
            return if (trimmed.isNullOrEmpty()) null else trimmed
        }

        internal fun credit(inferred: Inferred?): String? = when (inferred?.kind) {
            "named" -> inferred.name
            "various" -> "Various artists"
            else -> null
        }
    }
}

internal object AlbumSerializer : KSerializer<Album> {
    @Serializable
    private data class Wire(
        val id: String,
        val title: String,
        val artist: String? = null,
        @SerialName("track_count") val trackCount: Int,
        val year: Int? = null,
        @SerialName("duration_ms") val durationMs: Int? = null,
        @SerialName("inferred_artist") val inferredArtist: JsonElement? = null
    )

    private val fallbackJson: Json = Json { ignoreUnknownKeys = true }

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun deserialize(decoder: Decoder): Album {
        val wire = decoder.decodeSerializableValue(Wire.serializer())
        val json = (decoder as? JsonDecoder)?.json ?: fallbackJson
        val inferred = wire.inferredArtist?.let { element ->
            runCatching { json.decodeFromJsonElement(Album.Inferred.serializer(), element) }.getOrNull()
        }
        return Album(
            id = wire.id,
            title = wire.title,
            artist = wire.artist,
            trackCount = wire.trackCount,
            year = wire.year,
            durationMs = wire.durationMs,
            credit = Album.own(wire.artist) ?: Album.credit(inferred)
        )
    }

    override fun serialize(encoder: Encoder, value: Album) {
        encoder.encodeSerializableValue(
            Wire.serializer(),
            Wire(
                id = value.id,
                title = value.title,
                artist = value.artist,
                trackCount = value.trackCount,
                year = value.year,
                durationMs = value.durationMs,
                inferredArtist = null
            )
        )
    }
}

@Serializable(with = AlbumDetailSerializer::class)
data class AlbumDetail(
    val album: Album,
    val tracks: List<Track>,
    val savedEdition: SavedEdition? = null,
    val anchor: CatalogAnchor? = null,
    val choiceRevision: Int = 0,
    val needsChoice: Boolean = false
)

internal object AlbumDetailSerializer : KSerializer<AlbumDetail> {
    @Serializable
    private data class TracksWire(
        val items: List<Track>
    )

    @Serializable
    private data class ChoiceStateWire(
        val status: String,
        val edition: SavedEdition? = null
    )

    @Serializable
    private data class ChoiceWire(
        val revision: Int,
        val state: ChoiceStateWire
    )

    @Serializable
    private data class Wire(
        @SerialName("release") val album: Album,
        val tracks: TracksWire,
        @SerialName("saved_edition") val savedEdition: JsonElement? = null,
        @SerialName("catalog_anchor") val anchor: JsonElement? = null
    )

    private val fallbackJson: Json = Json { ignoreUnknownKeys = true }

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun deserialize(decoder: Decoder): AlbumDetail {
        val wire = decoder.decodeSerializableValue(Wire.serializer())
        val json = (decoder as? JsonDecoder)?.json ?: fallbackJson
        val choice = wire.savedEdition?.let { element ->
            runCatching { json.decodeFromJsonElement(ChoiceWire.serializer(), element) }.getOrNull()
        }
        val anchor = wire.anchor?.let { element ->
            runCatching { json.decodeFromJsonElement(CatalogAnchor.serializer(), element) }.getOrNull()
        }
        return AlbumDetail(
            album = wire.album,
            tracks = wire.tracks.items,
            savedEdition = if (choice?.state?.status == "ready") choice.state.edition else null,
            anchor = anchor,
            choiceRevision = choice?.revision ?: 0,
            needsChoice = choice?.state?.status == "needs_choice"
        )
    }

    override fun serialize(encoder: Encoder, value: AlbumDetail) {
        val json = (encoder as? JsonEncoder)?.json ?: fallbackJson
        val choiceElement = when {
            value.savedEdition != null -> json.encodeToJsonElement(
                ChoiceWire.serializer(),
                ChoiceWire(
                    revision = value.choiceRevision,
                    state = ChoiceStateWire(status = "ready", edition = value.savedEdition)
                )
            )
            value.needsChoice -> json.encodeToJsonElement(
                ChoiceWire.serializer(),
                ChoiceWire(
                    revision = value.choiceRevision,
                    state = ChoiceStateWire(status = "needs_choice", edition = null)
                )
            )
            else -> null
        }
        val anchorElement = value.anchor?.let {
            json.encodeToJsonElement(CatalogAnchor.serializer(), it)
        }
        encoder.encodeSerializableValue(
            Wire.serializer(),
            Wire(
                album = value.album,
                tracks = TracksWire(value.tracks),
                savedEdition = choiceElement,
                anchor = anchorElement
            )
        )
    }
}

class Library(internal val api: HitoAPI) {
    suspend fun filtersByAvailability(): Boolean {
        val query = listOf(QueryParam("offset", "0"), QueryParam("limit", "1"))
        val response = api.getWithResponse<Page<Track>>(listOf("api", "v1", "recordings"), query)
        return response.headers[Availability.HEADER] == "all"
    }

    suspend fun tracks(
        offset: Int,
        search: String? = null,
        liked: Boolean = false,
        artist: String? = null,
        sort: TrackSort? = null,
        availability: Availability? = null
    ): Page<Track> {
        val query = paging(offset).toMutableList()
        if (sort != null) query.add(QueryParam("sort", sort.rawValue))
        if (liked) query.add(QueryParam("liked", "true"))
        if (artist != null) query.add(QueryParam("artist", artist))
        if (!search.isNullOrEmpty()) query.add(QueryParam("q", search))
        if (availability != null) query.add(QueryParam("availability", availability.rawValue))
        try {
            val response = api.getWithResponse<Page<Track>>(listOf("api", "v1", "recordings"), query)
            if (availability != null && response.headers[Availability.HEADER] != availability.rawValue) {
                throw Availability.Unconfirmed()
            }
            return response.value
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 400 && (sort == TrackSort.ALBUM || sort == TrackSort.DURATION)) {
                throw TrackSort.Unsupported(sort)
            }
            throw error
        }
    }

    suspend fun albums(offset: Int, search: String? = null): Page<Album> {
        val filter = if (search != null) {
            listOf(QueryParam("q", search))
        } else {
            listOf(QueryParam("sort", "recent"))
        }
        return api.get(listOf("api", "v1", "releases"), paging(offset) + filter)
    }

    suspend fun album(id: String): AlbumDetail =
        api.get(
            listOf("api", "v1", "releases", id),
            listOf(QueryParam("offset", "0"), QueryParam("limit", "200"))
        )

    suspend fun artists(offset: Int, search: String? = null): Page<Artist> {
        val query = paging(offset).toMutableList()
        if (!search.isNullOrEmpty()) query.add(QueryParam("q", search))
        return api.get(listOf("api", "v1", "artists"), query)
    }

    private fun paging(offset: Int): List<QueryParam> =
        listOf(QueryParam("offset", offset.toString()), QueryParam("limit", PAGE_SIZE.toString()))

    companion object {
        const val PAGE_SIZE: Int = 50
    }
}

enum class Availability(val rawValue: String) {
    PLAYABLE("available_or_service"),
    NO_SOURCE("no_source");

    class Unconfirmed : Exception(MESSAGE) {
        override fun equals(other: Any?): Boolean = other is Unconfirmed

        override fun hashCode(): Int = javaClass.hashCode()

        companion object {
            const val MESSAGE: String = "This server didn't apply the filter. Update the server to use it."
        }
    }

    val label: String
        get() = when (this) {
            PLAYABLE -> "Has a source"
            NO_SOURCE -> "No source"
        }

    companion object {
        const val HEADER: String = "Hito-Recordings-Availability"
    }
}

@Serializable
data class Artist(
    val id: String,
    val name: String,
    @SerialName("recording_count") val trackCount: Int,
    @SerialName("release_count") val albumCount: Int,
    @SerialName("featured_recording_count") val appearanceCount: Int? = null
) {
    val countLabel: String
        get() {
            fun count(value: Int, one: String, many: String): String =
                "$value ${if (value == 1) one else many}"
            if (trackCount > 0) return count(trackCount, "track", "tracks")
            if (albumCount > 0) return count(albumCount, "album", "albums")
            return count(appearanceCount ?: 0, "appearance", "appearances")
        }
}

enum class TrackSort(val rawValue: String) {
    RECENT("recent"),
    TITLE("title"),
    ARTIST("artist"),
    YEAR("year"),
    ALBUM("album"),
    DURATION("duration");

    data class Unsupported(val sort: TrackSort) : Exception(
        "This server can't sort by ${sort.label.lowercase()} yet. Update the server to use it."
    ) {
        override val message: String
            get() = "This server can't sort by ${sort.label.lowercase()} yet. Update the server to use it."
    }

    val label: String
        get() = when (this) {
            RECENT -> "Recently added"
            TITLE -> "Title"
            ARTIST -> "Artist"
            YEAR -> "Year"
            ALBUM -> "Album"
            DURATION -> "Duration"
        }
}
