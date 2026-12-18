package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class SourcePreparation(
    private val api: HitoAPI
) {
    data class Status(
        val message: String,
        val percent: Int?,
        val eta: String?,
        val reason: String?,
        val ready: Boolean,
        val finished: Boolean
    )

    @Serializable
    private data class Wire(
        val phase: String,
        @SerialName("progress_basis_points") val progressBasisPoints: Int? = null,
        @SerialName("eta_seconds") val etaSeconds: Int? = null,
        val reason: String? = null
    )

    @Serializable
    private data class Start(
        @SerialName("request_id") val requestId: String
    )

    @Serializable
    private data class Receipt(
        @SerialName("preparation_id") val preparationId: String
    )

    suspend fun start(recording: String, source: String) {
        api.post<Start, Receipt>(
            listOf("api", "v1", "recordings", recording, "sources", source, "preparation"),
            Start(requestId = UUID.randomUUID().toString().lowercase())
        )
    }

    suspend fun status(recording: String, source: String): Status? {
        val wire = try {
            api.get<Wire>(
                listOf("api", "v1", "recordings", recording, "sources", source, "preparation")
            )
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) return null
            throw error
        }
        val preparing = wire.phase == "preparing"
        return Status(
            message = PHASES[wire.phase] ?: "Audio preparation is in progress.",
            percent = if (preparing) wire.progressBasisPoints?.let { it / 100 } else null,
            eta = if (preparing) wire.etaSeconds?.let { "Estimated time remaining: $it seconds." } else null,
            reason = wire.reason?.let { REASONS[it] },
            ready = wire.phase == "ready",
            finished = SETTLED.contains(wire.phase)
        )
    }

    companion object {
        private val PHASES: Map<String, String> = mapOf(
            "queued" to "Audio preparation is queued.",
            "submitting" to "Requesting audio preparation…",
            "preparing" to "Preparing audio…",
            "ready" to "Audio preparation finished.",
            "blocked" to "Audio preparation is blocked.",
            "failed" to "Audio preparation failed.",
            "submission_unknown" to "The music service request could not be confirmed.",
            "cancelled" to "Audio preparation stopped because access changed."
        )

        private val REASONS: Map<String, String> = mapOf(
            "authorization_required" to "Reconnect your music service to continue.",
            "quota_reached" to "Your music service quota has been reached.",
            "rate_limited" to "Your music service is limiting requests.",
            "provider_restricted" to "Your music service restricts this audio.",
            "source_unavailable" to "This audio is unavailable from your music service.",
            "source_changed" to "This audio source changed. Check availability again.",
            "unsupported" to "Your music service does not support this preparation.",
            "provider_unavailable" to "Your music service is temporarily unavailable.",
            "invalid_response" to "Your music service returned an invalid response."
        )

        private val SETTLED: Set<String> = setOf(
            "ready",
            "blocked",
            "failed",
            "submission_unknown",
            "cancelled"
        )
    }
}
