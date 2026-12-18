package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

class MetadataHistory(private val api: HitoAPI) {
    sealed interface Origin {
        data object File : Origin
        data class Provider(val recording: String?, val revision: String?) : Origin
        data object Legacy : Origin
    }

    data class Tag(
        val label: String,
        val value: String?,
        val place: String?
    )

    data class Observation(
        val id: String,
        val heading: String,
        val summary: String,
        val whenAt: Instant?,
        val origin: Origin,
        val tags: List<Tag>
    )

    data class Page(
        val observations: List<Observation>,
        val selected: String?,
        val next: Int?
    )

    @Serializable
    internal data class Location(
        val kind: String,
        val index: Int? = null
    )

    @Serializable
    internal data class Observed(
        val value: String,
        val location: Location
    )

    @Serializable
    internal data class Tags(
        val title: Observed? = null,
        val artist: Observed? = null,
        val album: Observed? = null,
        @SerialName("album_artist") val albumArtist: Observed? = null,
        val disc: Observed? = null,
        val track: Observed? = null
    ) {
        val ordered: List<Pair<String, Observed?>>
            get() = listOf(
                "Title" to title,
                "Artist" to artist,
                "Album" to album,
                "Album artist" to albumArtist,
                "Disc" to disc,
                "Track" to track
            )
    }

    @Serializable
    internal data class Wire(
        @SerialName("selected_observation") val selectedObservation: Selected? = null,
        val observations: Observations
    ) {
        @Serializable
        data class Selected(val id: String)

        @Serializable
        data class Item(
            val id: String,
            val provider: String,
            val origin: String,
            @SerialName("observed_at") val observedAt: Long? = null,
            @SerialName("provider_recording_id") val providerRecordingId: String? = null,
            @SerialName("provider_revision") val providerRevision: String? = null,
            val title: String,
            val artist: String,
            val album: String? = null,
            val tags: Tags? = null
        )

        @Serializable
        data class Observations(
            val items: List<Item>,
            @SerialName("next_before") val nextBefore: Int? = null
        )
    }

    suspend fun page(recording: String, before: Int?): Page {
        val query = if (before != null) listOf(QueryParam("before", before.toString())) else emptyList()
        val wire = api.get<Wire>(listOf("api", "v1", "recordings", recording, "metadata"), query)
        return Page(
            observations = wire.observations.items.map { observation(it) },
            selected = wire.selectedObservation?.id,
            next = wire.observations.nextBefore
        )
    }

    companion object {
        internal fun observation(item: Wire.Item): Observation {
            val origin = when (item.origin) {
                "provider_response" -> Origin.Provider(
                    recording = item.providerRecordingId,
                    revision = item.providerRevision
                )
                "legacy_normalized" -> Origin.Legacy
                else -> Origin.File
            }
            val tags = if (origin == Origin.File) {
                (item.tags ?: Tags()).ordered.map { (label, tag) ->
                    val place = tag?.let {
                        if (it.location.kind == "format") {
                            "File tags"
                        } else {
                            "Audio stream ${(it.location.index ?: 0) + 1}"
                        }
                    }
                    Tag(label = label, value = tag?.value, place = place)
                }
            } else {
                emptyList()
            }
            return Observation(
                id = item.id,
                heading = "Metadata read from ${if (item.provider == "local") "local file" else item.provider}",
                summary = "${item.title} · ${item.artist} · ${item.album ?: "Unknown album"}",
                whenAt = item.observedAt?.let { Instant.ofEpochSecond(it) },
                origin = origin,
                tags = tags
            )
        }
    }
}
