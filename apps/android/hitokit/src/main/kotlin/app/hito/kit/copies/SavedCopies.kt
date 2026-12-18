package app.hito.kit.copies

import app.hito.kit.api.HitoAPI
import java.util.Locale
import java.util.UUID
import kotlin.math.min
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class SavedCopy(
    val intentId: String,
    val state: State,
    val error: String?,
    val bytesReceived: Long,
    val totalBytes: Long?,
    val matchesSourceChoice: Boolean
) {
    @Serializable
    enum class State {
        @SerialName("queued") QUEUED,
        @SerialName("running") RUNNING,
        @SerialName("verifying") VERIFYING,
        @SerialName("ready") READY,
        @SerialName("failed") FAILED
    }

    val transferring: Boolean
        get() = state == State.QUEUED || state == State.RUNNING || state == State.VERIFYING

    val progress: Double?
        get() {
            if (state != State.RUNNING || totalBytes == null || totalBytes <= 0L) return null
            return min(1.0, bytesReceived.toDouble() / totalBytes.toDouble())
        }

    val summary: String
        get() = when (state) {
            State.READY -> if (matchesSourceChoice) {
                "Saved on your server. Plays from the copy when the service can't."
            } else {
                "A copy from a previous source is saved on your server."
            }
            State.QUEUED -> when (error) {
                "insufficient_storage" -> "Not enough disk space on your server. Hito will try again."
                "provider_unavailable" -> "The music service didn't deliver the audio. Hito will try again."
                else -> "Waiting to save a copy."
            }
            State.RUNNING -> {
                if (totalBytes == null || totalBytes <= 0L) {
                    "Saving a copy on your server…"
                } else {
                    "Saving a copy on your server… ${megabytes(bytesReceived)} of ${megabytes(totalBytes)} MB"
                }
            }
            State.VERIFYING -> "Checking the saved audio…"
            State.FAILED -> "The copy wasn't saved. Remove it, then try again."
        }

    private fun megabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f", bytes.toDouble() / 1_000_000.0)
}

class SavedCopies(
    private val api: HitoAPI
) {
    data class Refused(
        val reason: String
    ) : Exception(reason)

    @Serializable
    private data class StatusWire(
        val status: SavedCopy.State,
        @SerialName("intent_id") val intentId: String,
        val error: String? = null,
        @SerialName("bytes_received") val bytesReceived: Long,
        @SerialName("total_bytes") val totalBytes: Long? = null,
        @SerialName("matches_source_choice") val matchesSourceChoice: Boolean
    )

    @Serializable
    private data class RequestBody(
        @SerialName("request_id") val requestId: String
    )

    @Serializable
    private data class Receipt(
        @SerialName("intent_id") val intentId: String
    )

    suspend fun status(recording: String): SavedCopy? {
        val found = try {
            api.get<StatusWire?>(listOf("api", "v1", "recordings", recording, "download"))
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) return null
            throw error
        }
        return found?.let {
            SavedCopy(
                intentId = it.intentId,
                state = it.status,
                error = it.error,
                bytesReceived = it.bytesReceived,
                totalBytes = it.totalBytes,
                matchesSourceChoice = it.matchesSourceChoice
            )
        }
    }

    suspend fun save(recording: String, request: UUID): String =
        try {
            api.postExplained<RequestBody, Receipt>(
                listOf("api", "v1", "recordings", recording, "download"),
                RequestBody(requestId = request.toString())
            ).intentId
        } catch (refusal: HitoAPI.Refusal) {
            if (refusal.status != 409) {
                throw HitoAPI.Problem.Refused(refusal.status)
            }
            throw Refused(reason = refusal.reason ?: "Hito can't save a copy of this track right now.")
        }

    suspend fun remove(intent: String) {
        api.delete<Unit>(listOf("api", "v1", "downloads", intent))
    }
}
