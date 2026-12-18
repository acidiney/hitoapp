package app.hito.kit.lyrics

import app.hito.kit.api.HitoAPI
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class LyricLine(
    val start: Double,
    val end: Double,
    val text: String
)

sealed interface LyricsResult {
    data class Lines(val lines: List<LyricLine>, val from: String) : LyricsResult
    data object None : LyricsResult
}

class Lyrics(private val api: HitoAPI) {
    @Serializable
    internal data class Providers(
        val items: List<Provider>
    )

    @Serializable
    internal data class Provider(
        @SerialName("observation_id") val observationId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        val label: String
    )

    @Serializable
    internal data class Read(
        @SerialName("observation_id") val observationId: String,
        @SerialName("installation_revision") val installationRevision: Int
    )

    @Serializable
    internal data class Lookup(
        val status: String,
        val document: Document? = null
    )

    @Serializable
    internal data class Document(
        val lyrics: Timed? = null
    )

    @Serializable
    internal data class Timed(
        val lines: List<Line>
    )

    @Serializable
    internal data class Line(
        @SerialName("start_ms") val startMs: Int,
        @SerialName("end_ms") val endMs: Int,
        val text: String
    )

    suspend fun load(recordingId: String): LyricsResult {
        val providers = try {
            api.get<Providers>(listOf("api", "v1", "recordings", recordingId, "lyrics", "providers"))
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) return LyricsResult.None
            throw error
        }
        val provider = providers.items.firstOrNull() ?: return LyricsResult.None
        val lookup = api.post<Read, Lookup>(
            listOf("api", "v1", "recordings", recordingId, "lyrics"),
            Read(
                observationId = provider.observationId,
                installationRevision = provider.installationRevision
            )
        )
        val lines = lookup.document?.lyrics?.lines
        if (lookup.status != "ready" || lines.isNullOrEmpty()) return LyricsResult.None
        return LyricsResult.Lines(
            lines = lines.map {
                LyricLine(
                    start = it.startMs.toDouble() / 1000.0,
                    end = it.endMs.toDouble() / 1000.0,
                    text = it.text
                )
            },
            from = provider.label
        )
    }
}
