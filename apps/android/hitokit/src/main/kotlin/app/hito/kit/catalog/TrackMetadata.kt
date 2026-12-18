package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Likes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

class TrackMetadata(
    private val api: HitoAPI,
    private val device: String
) {
    enum class Field(val rawValue: String) {
        TITLE("title"),
        ARTIST("artist")
    }

    data class Value(
        val value: String,
        val source: String?,
        val personal: String?
    ) {
        fun note(field: String): String =
            "${if (personal == null) "Following source metadata" else "Personal $field"} · Source $field: ${source ?: "Not provided by source"}"
    }

    data class Credit(
        val name: String,
        val join: String?
    )

    data class Details(
        val title: Value,
        val artist: Value,
        val facts: List<String>,
        val musicBrainz: String?,
        val credits: String?
    )

    @Serializable
    internal data class Wire(
        val title: Text,
        val artist: Text,
        @SerialName("musicbrainz_recording_id") val musicbrainzRecordingId: String? = null,
        @SerialName("release_facts") val releaseFacts: Facts? = null,
        @SerialName("audio_format") val audioFormat: Format? = null,
        @SerialName("selected_observation") val selectedObservation: Observation? = null,
        @SerialName("credited_artists") val creditedArtists: List<Credited>? = null
    ) {
        @Serializable
        data class Text(
            val value: String,
            val inherited: String? = null,
            val personal: String? = null
        )

        @Serializable
        data class Facts(
            val year: Int? = null,
            val label: String? = null
        )

        @Serializable
        data class Format(
            val format: String? = null,
            @SerialName("bit_depth") val bitDepth: Int? = null,
            @SerialName("sample_rate_hz") val sampleRateHz: Int? = null
        )

        @Serializable
        data class Observation(
            val album: String? = null
        )

        @Serializable
        data class Credited(
            val name: String,
            val join: String? = null
        )
    }

    @Serializable
    internal data class Batch(
        @SerialName("device_id") val deviceId: String,
        val operations: List<Operation>
    )

    @Serializable
    internal data class Operation(
        val id: String,
        val action: Action
    )

    @Serializable
    internal data class Action(
        val kind: String,
        @SerialName("recording_id") val recordingId: String,
        val title: String? = null,
        val artist: String? = null
    )

    suspend fun load(recording: String): Details {
        val wire = api.get<Wire>(listOf("api", "v1", "recordings", recording, "metadata"))
        val format = wire.audioFormat?.let { fmt ->
            listOfNotNull(
                fmt.format?.uppercase(),
                fmt.bitDepth?.let { "$it-bit" },
                fmt.sampleRateHz?.let { rate(it) }
            ).joinToString(" · ")
        }
        val facts = listOfNotNull(
            wire.selectedObservation?.album,
            wire.releaseFacts?.year?.toString(),
            wire.releaseFacts?.label,
            format
        ).filter { it.isNotEmpty() }
        return Details(
            title = Value(value = wire.title.value, source = wire.title.inherited, personal = wire.title.personal),
            artist = Value(value = wire.artist.value, source = wire.artist.inherited, personal = wire.artist.personal),
            facts = facts,
            musicBrainz = wire.musicbrainzRecordingId,
            credits = creditLine((wire.creditedArtists ?: emptyList()).map { Credit(name = it.name, join = it.join) })
        )
    }

    suspend fun save(recording: String, field: Field, personal: String?) {
        val kind = "recording_${field.rawValue}_${if (personal == null) "inherit" else "set"}"
        val action = Action(
            kind = kind,
            recordingId = recording,
            title = if (field == Field.TITLE) personal else null,
            artist = if (field == Field.ARTIST) personal else null
        )
        val operation = UUID.randomUUID().toString().lowercase()
        val receipt = api.post<Batch, Likes.Receipt>(
            listOf("api", "v1", "sync"),
            Batch(deviceId = device, operations = listOf(Operation(id = operation, action = action)))
        )
        if (receipt.acknowledged.none { it.lowercase() == operation }) {
            throw Likes.Problem.NotAcknowledged
        }
    }

    companion object {
        fun creditLine(credits: List<Credit>): String? {
            if (credits.isEmpty()) return null
            return credits.mapIndexed { index, credit ->
                credit.name + if (index + 1 < credits.size) (credit.join ?: ", ") else ""
            }.joinToString("")
        }

        internal fun rate(hertz: Int): String {
            val kilo = hertz.toDouble() / 1000.0
            return if (kilo == kilo.toLong().toDouble()) "${kilo.toLong()} kHz" else "$kilo kHz"
        }
    }
}
