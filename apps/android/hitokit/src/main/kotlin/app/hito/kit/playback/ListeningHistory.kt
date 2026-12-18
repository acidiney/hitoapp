package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder

class ListeningHistory(
    private val api: HitoAPI
) {
    data class Entry(
        val track: Track,
        val positionMs: Int
    ) {
        val id: String
            get() = track.id

        val resumePosition: Double
            get() {
                val duration = track.durationMs
                if (duration > 0 && positionMs >= duration - 500) return 0.0
                return positionMs.toDouble() / 1000.0
            }
    }

    data class Found(
        val entries: List<Entry>,
        val enabled: Boolean
    ) {
        val summary: String
            get() = "${entries.size} recently played ${if (entries.size == 1) "track" else "tracks"}"
    }

    @Serializable(with = RowSerializer::class)
    private data class Row(
        val track: Track,
        val positionMs: Int
    )

    private object RowSerializer : KSerializer<Row> {
        @Serializable
        private data class PositionWire(
            @SerialName("position_ms") val positionMs: Int
        )

        override val descriptor: SerialDescriptor = PositionWire.serializer().descriptor

        override fun deserialize(decoder: Decoder): Row {
            val jsonDecoder = decoder as? JsonDecoder
                ?: throw SerializationException("ListeningHistory.Row requires JSON")
            val element = jsonDecoder.decodeJsonElement()
            val track = jsonDecoder.json.decodeFromJsonElement(Track.serializer(), element)
            val position = jsonDecoder.json.decodeFromJsonElement(PositionWire.serializer(), element)
            return Row(track = track, positionMs = position.positionMs)
        }

        override fun serialize(encoder: Encoder, value: Row) {
            throw SerializationException("Serialization is not supported")
        }
    }

    @Serializable
    private data class ActivityWire(
        val history: List<Row>
    )

    @Serializable
    private data class PreferenceWire(
        val enabled: Boolean
    )

    suspend fun load(): Found = coroutineScope {
        val activity = async { api.get<ActivityWire>(listOf("api", "v1", "activity")) }
        val preference = async { api.get<PreferenceWire>(listOf("api", "v1", "history", "preferences")) }
        val rows = activity.await()
        val saved = preference.await()
        Found(
            entries = rows.history.map { Entry(track = it.track, positionMs = it.positionMs) },
            enabled = saved.enabled
        )
    }
}
