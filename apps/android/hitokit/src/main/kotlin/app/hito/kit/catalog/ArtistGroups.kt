package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.Page
import app.hito.kit.api.QueryParam
import app.hito.kit.library.Album
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = ArtistGroupSerializer::class)
data class ArtistGroup(
    val id: String,
    val name: String,
    val recordingId: String,
    val associationId: String,
    val recordingCount: Int,
    val releaseCount: Int
) {
    val artworkPath: List<String>
        get() = listOf("api", "v1", "recordings", recordingId, "artwork")
}

internal object ArtistGroupSerializer : KSerializer<ArtistGroup> {
    @Serializable
    private data class NameWire(
        val value: String,
        @SerialName("recording_id") val recordingId: String,
        @SerialName("association_id") val associationId: String
    )

    @Serializable
    private data class GroupWire(
        val id: String,
        val name: NameWire,
        @SerialName("recording_count") val recordingCount: Int,
        @SerialName("release_count") val releaseCount: Int
    )

    override val descriptor: SerialDescriptor = GroupWire.serializer().descriptor

    override fun deserialize(decoder: Decoder): ArtistGroup {
        val wire = decoder.decodeSerializableValue(GroupWire.serializer())
        return ArtistGroup(
            id = wire.id,
            name = wire.name.value,
            recordingId = wire.name.recordingId,
            associationId = wire.name.associationId,
            recordingCount = wire.recordingCount,
            releaseCount = wire.releaseCount
        )
    }

    override fun serialize(encoder: Encoder, value: ArtistGroup) {
        encoder.encodeSerializableValue(
            GroupWire.serializer(),
            GroupWire(
                id = value.id,
                name = NameWire(
                    value = value.name,
                    recordingId = value.recordingId,
                    associationId = value.associationId
                ),
                recordingCount = value.recordingCount,
                releaseCount = value.releaseCount
            )
        )
    }
}

data class ArtistGroupDetail(
    val group: ArtistGroup,
    val tracks: List<Track>,
    val tracksTotal: Int,
    val albums: List<Album>
) {
    val stats: String
        get() = ArtistPage.counts(tracks = group.recordingCount, albums = group.releaseCount, featured = 0)
}

data class ReleaseGroup(
    val id: String,
    val title: String,
    val kind: Kind?,
    val year: String?
) {
    enum class Kind(val rawValue: String) {
        ALBUM("album"),
        EP("ep"),
        SINGLE("single");

        internal val section: String
            get() = when (this) {
                ALBUM -> "Albums"
                EP -> "EPs"
                SINGLE -> "Singles"
            }

        companion object {
            fun fromRawValue(raw: String?): Kind? = entries.firstOrNull { it.rawValue == raw }
        }
    }

    data class Section(
        val title: String,
        val items: List<ReleaseGroup>
    )

    companion object {
        fun sections(items: List<ReleaseGroup>): List<Section> {
            val kinds = Kind.entries.map { kind ->
                Section(title = kind.section, items = items.filter { it.kind == kind })
            }
            val other = Section(title = "Other", items = items.filter { it.kind == null })
            return (kinds + other).filter { it.items.isNotEmpty() }
        }
    }
}

sealed interface DiscographyRead {
    data class Available(val items: List<ReleaseGroup>, val continuation: String?) : DiscographyRead
    data class Unavailable(val reason: String) : DiscographyRead
}

class ArtistGroups(private val api: HitoAPI) {
    @Serializable
    internal data class Member(
        val recording: Track
    )

    @Serializable
    internal data class Detail(
        val group: ArtistGroup,
        val recordings: Page<Member>,
        val releases: Page<Album>
    )

    @Serializable
    internal data class Read(
        val limit: Int,
        val continuation: String? = null
    )

    @Serializable
    internal data class Listed(
        val status: String,
        val continuation: String? = null,
        val page: Content? = null
    ) {
        @Serializable
        data class Item(
            val id: String,
            val title: String,
            val kind: String? = null,
            @SerialName("first_release_date") val firstReleaseDate: String? = null
        )

        @Serializable
        data class Content(
            val items: List<Item>
        )
    }

    @Serializable
    internal data class Owned(
        @SerialName("release_group_ids") val releaseGroupIds: List<String>
    )

    @Serializable
    internal data class Holdings(
        val groups: List<Entry>
    ) {
        @Serializable
        data class Entry(
            @SerialName("release_group_id") val releaseGroupId: String,
            val albums: List<AlbumRef>
        ) {
            @Serializable
            data class AlbumRef(
                @SerialName("release_id") val releaseId: String
            )
        }
    }

    suspend fun detail(id: String): ArtistGroupDetail {
        val read = api.get<Detail>(listOf("api", "v1", "artist-identity-groups", id))
        return ArtistGroupDetail(
            group = read.group,
            tracks = read.recordings.items.map { it.recording },
            tracksTotal = read.recordings.total,
            albums = read.releases.items
        )
    }

    suspend fun named(credit: String): List<ArtistGroup> {
        val query = listOf(QueryParam("q", credit), QueryParam("limit", "20"))
        val page = api.get<Page<ArtistGroup>>(listOf("api", "v1", "artist-identity-groups"), query)
        val wanted = credit.lowercase()
        return page.items.filter { it.name.lowercase() == wanted }
    }

    suspend fun chosen(offset: Int): Page<ArtistGroup> {
        val query = listOf(
            QueryParam("offset", offset.toString()),
            QueryParam("limit", Library.PAGE_SIZE.toString())
        )
        return api.get(listOf("api", "v1", "artist-identity-groups"), query)
    }

    suspend fun discography(group: ArtistGroup, continuation: String?): DiscographyRead {
        val listed = api.post<Read, Listed>(
            association(group) + "discography",
            Read(limit = PAGE_SIZE, continuation = continuation)
        )
        if (listed.status != "available") {
            return DiscographyRead.Unavailable(explain(listed.status))
        }
        val items = (listed.page?.items ?: emptyList()).map { item ->
            ReleaseGroup(
                id = item.id,
                title = item.title,
                kind = ReleaseGroup.Kind.fromRawValue(item.kind),
                year = item.firstReleaseDate?.take(4)
            )
        }
        return DiscographyRead.Available(items, continuation = listed.continuation)
    }

    suspend fun library(group: ArtistGroup, releaseGroups: List<String>): Map<String, String> {
        if (releaseGroups.isEmpty()) return emptyMap()
        val owned = api.post<Owned, Holdings>(
            association(group) + listOf("discography", "library"),
            Owned(releaseGroupIds = releaseGroups)
        )
        val albums = mutableMapOf<String, String>()
        for (entry in owned.groups) {
            val first = entry.albums.firstOrNull()
            if (first != null) {
                albums[entry.releaseGroupId] = first.releaseId
            }
        }
        return albums
    }

    private fun association(group: ArtistGroup): List<String> =
        listOf("api", "v1", "recordings", group.recordingId, "artist-associations", group.associationId)

    companion object {
        internal const val PAGE_SIZE: Int = 50

        internal fun explain(status: String): String = when (status) {
            "disabled" -> "Track details from plugins are off in your settings."
            "unsupported", "type_filter_unsupported" -> "This artist's catalog can't list releases."
            "cancelled" -> "Loading the discography was cancelled. Try again."
            else -> "Couldn't load the discography. Your own albums are still listed."
        }
    }
}
