package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Track
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class SourceAttachment(
    private val api: HitoAPI
) {
    sealed class Problem : Exception() {
        data object NotYours : Problem()
        data object Taken : Problem()
        data object LinkNotFound : Problem()

        val messageText: String
            get() = when (this) {
                NotYours -> "Sources can only be added to tracks in your own library."
                Taken -> "This match is already a source for another track, or the track changed. Search again."
                LinkNotFound -> "The service couldn't find a track at that link. Check the link and try again."
            }
    }

    @Serializable
    data class Candidate(
        @SerialName("installation_id") val installationId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        @SerialName("provider_recording_id") val providerRecordingId: String
    )

    data class Review(
        val stamp: String,
        val title: String,
        val artist: String?,
        val album: String?,
        val durationMs: Int?
    )

    data class Comparison(
        val text: String,
        val close: Boolean
    )

    @Serializable
    private data class ReleaseWire(
        val title: String
    )

    @Serializable
    private data class FoundWire(
        val title: String,
        val artist: String,
        @SerialName("duration_ms") val durationMs: Int? = null,
        val release: ReleaseWire? = null
    )

    @Serializable
    private data class Wire(
        @SerialName("review_stamp") val reviewStamp: String,
        val candidate: FoundWire
    )

    @Serializable
    private data class LookupBody(
        @SerialName("installation_id") val installationId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        val reference: String
    )

    @Serializable
    private data class AttachBody(
        val candidate: Candidate,
        @SerialName("review_stamp") val reviewStamp: String
    )

    suspend fun lookup(
        recording: String,
        installationId: String,
        revision: Int,
        reference: String
    ): Candidate {
        val body = LookupBody(
            installationId = installationId,
            installationRevision = revision,
            reference = reference.trim()
        )
        return try {
            refusing {
                api.post(
                    listOf("api", "v1", "recordings", recording, "sources", "lookup"),
                    body
                )
            }
        } catch (_: Problem.NotYours) {
            throw Problem.LinkNotFound
        }
    }

    suspend fun review(recording: String, candidate: Candidate): Review {
        val wire = refusing {
            api.post<Candidate, Wire>(
                listOf("api", "v1", "recordings", recording, "sources", "review"),
                candidate
            )
        }
        return Review(
            stamp = wire.reviewStamp,
            title = wire.candidate.title,
            artist = artist(wire.candidate.artist),
            album = wire.candidate.release?.title,
            durationMs = wire.candidate.durationMs
        )
    }

    suspend fun attach(recording: String, candidate: Candidate, stamp: String): Track =
        refusing {
            api.post(
                listOf("api", "v1", "recordings", recording, "sources", "attach"),
                AttachBody(candidate = candidate, reviewStamp = stamp)
            )
        }

    private inline fun <Value> refusing(work: () -> Value): Value =
        try {
            work()
        } catch (error: HitoAPI.Problem.Refused) {
            when (error.status) {
                404 -> throw Problem.NotYours
                409 -> throw Problem.Taken
                else -> throw error
            }
        }

    companion object {
        fun artist(name: String): String? {
            val trimmed = name.trim()
            return if (trimmed.isEmpty() || trimmed.lowercase() == "unknown artist") null else trimmed
        }

        fun compare(saved: Int?, candidate: Int?): Comparison? {
            if (candidate == null) {
                return Comparison(text = "The candidate does not give a length.", close = false)
            }
            if (saved == null || saved <= 0) return null
            val difference = candidate - saved
            if (abs(difference) <= 3000) {
                return Comparison(text = "The lengths match.", close = true)
            }
            val seconds = (abs(difference).toDouble() / 1000.0).roundToInt()
            val amount = if (abs(difference) < 60_000) "$seconds seconds" else clock(abs(difference))
            val direction = if (difference > 0) "longer" else "shorter"
            return Comparison(
                text = "The candidate is $amount $direction than your saved track.",
                close = false
            )
        }

        fun clock(ms: Int): String {
            val total = ms / 1000
            return "${total / 60}:${String.format(Locale.US, "%02d", total % 60)}"
        }
    }
}
