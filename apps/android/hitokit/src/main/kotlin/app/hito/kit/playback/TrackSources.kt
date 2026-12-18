package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class TrackSources(
    private val api: HitoAPI
) {
    sealed class Problem : Exception() {
        data object Changed : Problem()
    }

    @Serializable
    enum class Mode {
        @SerialName("automatic") AUTOMATIC,
        @SerialName("manual") MANUAL,
        @SerialName("reviewed") REVIEWED;

        val label: String
            get() = when (this) {
                AUTOMATIC -> "Automatic source selection"
                MANUAL -> "Manual source selection"
                REVIEWED -> "Reviewed sources"
            }
    }

    data class Entry(
        val id: String,
        val primary: String,
        val secondary: String,
        val ready: Boolean,
        val state: String,
        val selectable: Boolean,
        val selected: Boolean,
        val pinned: Boolean,
        val bestGuess: Boolean,
        val local: Boolean,
        val canPrepare: Boolean
    )

    data class Choice(
        val mode: Mode,
        val revision: Int,
        val entries: List<Entry>
    ) {
        val modeLabel: String
            get() = mode.label
    }

    @Serializable
    private data class SourceWire(
        val id: String,
        val provider: String,
        val label: String,
        @SerialName("provider_label") val providerLabel: String? = null,
        val ready: Boolean,
        @SerialName("can_prepare") val canPrepare: Boolean? = null,
        @SerialName("match_kind") val matchKind: String? = null,
        @SerialName("device_id") val deviceId: String? = null
    )

    @Serializable
    private data class ItemWire(
        val selectable: Boolean,
        val selected: Boolean,
        val source: SourceWire
    )

    @Serializable
    private data class Wire(
        val mode: Mode,
        val revision: Int,
        val sources: List<ItemWire>
    )

    @Serializable
    private data class ChooseBody(
        @SerialName("request_id") val requestId: String,
        @SerialName("source_id") val sourceId: String
    )

    @Serializable
    private data class ResetBody(
        @SerialName("request_id") val requestId: String,
        @SerialName("expected_revision") val expectedRevision: Int
    )

    @Serializable
    private data class Receipt(
        val revision: Int
    )

    suspend fun load(recording: String): Choice {
        val wire = try {
            api.get<Wire>(listOf("api", "v1", "recordings", recording, "source-choice"))
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) {
                return Choice(mode = Mode.AUTOMATIC, revision = 0, entries = emptyList())
            }
            throw error
        }
        return Choice(
            mode = wire.mode,
            revision = wire.revision,
            entries = wire.sources.map { item ->
                val source = item.source
                val local = source.provider == "local"
                val service = source.providerLabel?.trim()
                val primary = if (local) {
                    source.label
                } else if (!service.isNullOrEmpty()) {
                    service
                } else {
                    source.label
                }
                val secondary = if (local) {
                    "Music folder"
                } else if (!service.isNullOrEmpty()) {
                    source.label.replace(" / ", " · ")
                } else {
                    "Music service"
                }
                val state = when {
                    source.deviceId != null -> "On this device"
                    source.ready -> "Ready"
                    else -> "Not prepared"
                }
                Entry(
                    id = source.id,
                    primary = primary,
                    secondary = secondary,
                    ready = source.ready,
                    state = state,
                    selectable = item.selectable,
                    selected = item.selected,
                    pinned = wire.mode == Mode.MANUAL && item.selected,
                    bestGuess = source.matchKind == "best_guess",
                    local = local,
                    canPrepare = source.canPrepare == true && !source.ready
                )
            }
        )
    }

    suspend fun choose(recording: String, source: String): Int =
        changing {
            api.post<ChooseBody, Receipt>(
                listOf("api", "v1", "recordings", recording, "source-choice"),
                ChooseBody(
                    requestId = UUID.randomUUID().toString().lowercase(),
                    sourceId = source
                )
            ).revision
        }

    suspend fun reset(recording: String, revision: Int): Int =
        changing {
            api.post<ResetBody, Receipt>(
                listOf("api", "v1", "recordings", recording, "source-choice", "reset"),
                ResetBody(
                    requestId = UUID.randomUUID().toString().lowercase(),
                    expectedRevision = revision
                )
            ).revision
        }

    private inline fun changing(work: () -> Int): Int =
        try {
            work()
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) throw Problem.Changed
            throw error
        }
}
