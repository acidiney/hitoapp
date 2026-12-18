package app.hito.kit.copies

import app.hito.kit.api.HitoAPI
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class RecordingCopies(
    private val api: HitoAPI
) {
    data class Copy(
        val id: String,
        val title: String,
        val line: String,
        val audio: String,
        val available: Boolean,
        val proof: String,
        val sources: List<String>,
        val canSeparate: Boolean
    )

    @Serializable
    private data class SourceWire(
        val label: String,
        val ready: Boolean
    )

    @Serializable
    private data class ItemWire(
        @SerialName("recording_id") val recordingId: String,
        val title: String,
        val artist: String,
        val album: String? = null,
        val available: Boolean,
        val canonical: Boolean,
        val proof: String? = null,
        val sources: List<SourceWire>
    )

    @Serializable
    private data class Wire(
        val copies: List<ItemWire>
    )

    @Serializable
    private data class SplitWire(
        val separate: Boolean
    )

    suspend fun load(recording: String): List<Copy> =
        api.get<Wire>(listOf("api", "v1", "recordings", recording, "copies")).copies.map { item ->
            Copy(
                id = item.recordingId,
                title = item.title,
                line = listOfNotNull(item.artist, item.album).joinToString(" · "),
                audio = if (item.available) "Audio ready" else "No audio ready",
                available = item.available,
                proof = item.proof?.let { PROOFS[it] } ?: "Shown in your lists",
                sources = item.sources.map { if (it.ready) "${it.label} · ready" else it.label },
                canSeparate = !item.canonical
            )
        }

    suspend fun separate(copy: String): Boolean =
        api.post<Map<String, String>, SplitWire>(
            listOf("api", "v1", "recordings", copy, "copies", "split"),
            emptyMap()
        ).separate

    companion object {
        private val PROOFS: Map<String, String> = mapOf(
            "musicbrainz_recording" to "Same MusicBrainz recording in its tags",
            "isrc" to "Same ISRC"
        )
    }
}
