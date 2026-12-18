package app.hito.kit.media

import app.hito.kit.api.HitoAPI
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class ArtworkRetrieval(
    private val api: HitoAPI,
    private val pause: suspend (Duration) -> Unit = { delay(it) }
) {
    enum class Kind(val rawValue: String) {
        RECORDING("recording"),
        RELEASE("release"),
        PLAYLIST("playlist");

        internal val collection: String
            get() = "${rawValue}s"

        internal val receipts: String
            get() = when (this) {
                RECORDING -> "artwork-fetches"
                RELEASE -> "release-artwork-fetches"
                PLAYLIST -> "playlist-artwork-fetches"
            }

        internal val owner: String
            get() = "${rawValue}_id"
    }

    data class Subject(
        val kind: Kind,
        val id: String
    ) {
        companion object {
            fun fromPath(path: List<String>): Subject? {
                if (path.size != 5 || path[0] != "api" || path[1] != "v1" || path[4] != "artwork") return null
                val kind = Kind.entries.firstOrNull { it.collection == path[2] } ?: return null
                return Subject(kind = kind, id = path[3])
            }
        }
    }

    enum class Outcome {
        READY,
        UNAVAILABLE,
        FAILED,
        CANCELLED
    }

    @Serializable
    internal data class Availability(
        @SerialName("can_fetch") val canFetch: Boolean
    )

    @Serializable
    internal data class Receipt(
        val id: String,
        val status: String,
        @SerialName("recording_id") val recordingId: String? = null,
        @SerialName("release_id") val releaseId: String? = null,
        @SerialName("playlist_id") val playlistId: String? = null
    ) {
        val owner: String?
            get() = recordingId ?: releaseId ?: playlistId
    }

    suspend fun retrieve(subject: Subject): Outcome {
        val base = listOf("api", "v1", subject.kind.collection, subject.id, "artwork")
        val availability = api.get<Availability>(base + "availability")
        if (!availability.canFetch) return Outcome.UNAVAILABLE
        var receipt = admit(base + "fetch")
        for (attempt in 0 until POLLS) {
            if (receipt.owner != subject.id) return Outcome.FAILED
            when (receipt.status) {
                "ready" -> return Outcome.READY
                "cancelled" -> return Outcome.CANCELLED
                "queued", "running" -> Unit
                else -> return Outcome.FAILED
            }
            pause(1.seconds)
            receipt = api.get(listOf("api", "v1", subject.kind.receipts, receipt.id))
        }
        return Outcome.FAILED
    }

    private suspend fun admit(path: List<String>): Receipt {
        var rejected = 0
        while (true) {
            try {
                return api.postEmpty(path)
            } catch (error: HitoAPI.Problem.Refused) {
                if (error.status == 429 && rejected + 1 < ADMISSION_ATTEMPTS) {
                    rejected += 1
                    pause(2.seconds)
                } else {
                    throw error
                }
            }
        }
    }

    companion object {
        internal const val ADMISSION_ATTEMPTS: Int = 5
        internal const val POLLS: Int = 120
    }
}
