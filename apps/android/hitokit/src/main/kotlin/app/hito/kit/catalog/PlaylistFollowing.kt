package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Likes
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

class PlaylistFollowing(private val api: HitoAPI) {
    sealed class Problem : Exception() {
        data object Busy : Problem()
    }

    @Serializable
    enum class State {
        @SerialName("ready") READY,
        @SerialName("queued") QUEUED,
        @SerialName("running") RUNNING,
        @SerialName("failed") FAILED,
        @SerialName("paused") PAUSED;

        val label: String
            get() = when (this) {
                READY -> "Ready"
                QUEUED -> "Queued"
                RUNNING -> "Updating"
                FAILED -> "Update failed"
                PAUSED -> "Paused"
            }
    }

    @Serializable
    data class Change(
        val kind: String,
        val before: List<String>,
        val after: List<String>
    ) {
        val label: String
            get() = when (kind) {
                "capabilities" -> "Abilities"
                "credential" -> "Access token"
                else -> "Connection"
            }

        companion object {
            fun value(values: List<String>): String =
                if (values.isEmpty()) {
                    "None"
                } else {
                    values.map { it.replace("_", " ") }.sorted().joinToString(", ")
                }
        }
    }

    @Serializable
    data class Review(
        @SerialName("connection_name") val connectionName: String,
        @SerialName("installation_revision") val installationRevision: Int,
        @SerialName("service_revision") val serviceRevision: Int,
        val resumable: Boolean,
        val changes: List<Change>,
        @SerialName("reconnect_service_id") val reconnectServiceId: String? = null
    ) {
        val removed: Boolean
            get() = changes.any { it.kind == "removed" }

        val reconnectTitle: String
            get() = "Connect $connectionName again"

        val reconnectNote: String
            get() = "Connect $connectionName again and this playlist resumes updating."

        val sentence: String
            get() {
                val generic = "The $connectionName connection changed."
                if (changes.size != 1) return generic
                val change = changes.first()
                when (change.kind) {
                    "removed" -> return "The $connectionName connection was removed or replaced."
                    "credential" -> return "The saved access token for $connectionName changed."
                }
                if ("playlists" !in change.after) {
                    return "The $connectionName connection no longer offers playlists."
                }
                val gained = GAINED_ORDER
                    .filter { it.first in change.after && it.first !in change.before }
                    .map { it.second }
                return if (gained.isEmpty()) {
                    generic
                } else {
                    "The $connectionName connection now also offers ${joined(gained)}."
                }
            }

        companion object {
            private val GAINED_ORDER: List<Pair<String, String>> = listOf(
                "search" to "song search",
                "sources" to "playback",
                "source_links" to "song lookup from pasted links",
                "playlists" to "playlist import",
                "catalog" to "album and artist browsing",
                "metadata" to "track details",
                "lyrics" to "lyrics",
                "artwork" to "album covers",
                "source_preparation" to "faster playback",
                "backing_tracks" to "backing tracks",
                "featured" to "featured music on Discover",
                "dashboard" to "a service dashboard"
            )

            private fun joined(items: List<String>): String =
                if (items.size < 2) {
                    items.joinToString("")
                } else {
                    "${items.dropLast(1).joinToString(", ")} and ${items.last()}"
                }
        }
    }

    @Serializable
    data class Follow(
        val generation: Int,
        @SerialName("content_revision") val contentRevision: Int,
        val interval: String,
        @SerialName("status") val state: State,
        val review: Review? = null,
        @SerialName("last_refreshed_at") internal val lastRefreshedAt: Long,
        @SerialName("next_refresh_at") internal val nextRefreshAt: Long
    ) {
        val busy: Boolean
            get() = state == State.QUEUED || state == State.RUNNING

        val intervalLabel: String
            get() = if (interval == "hourly") "Every hour" else "Every day"

        val lastChecked: Instant
            get() = Instant.ofEpochSecond(lastRefreshedAt)

        val nextCheck: Instant
            get() = Instant.ofEpochSecond(nextRefreshAt)
    }

    @Serializable
    internal data class Refresh(
        @SerialName("request_id") val requestId: String
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class Resume(
        @SerialName("playlist_id") val playlistId: String,
        @SerialName("expected_generation") val expectedGeneration: Int,
        @SerialName("installation_revision") val installationRevision: Int,
        @SerialName("service_revision") val serviceRevision: Int,
        @EncodeDefault val kind: String = "playlist_follow_resume"
    )

    @Serializable
    internal data class ResumeChange(
        val id: String,
        val action: Resume
    )

    @Serializable
    internal data class ResumeBatch(
        @SerialName("device_id") val deviceId: String,
        val operations: List<ResumeChange>
    )

    suspend fun status(playlist: String): Follow =
        api.get(listOf("api", "v1", "playlists", playlist, "follow"))

    suspend fun refresh(playlist: String, request: String) {
        try {
            api.post<Refresh, Unit>(
                listOf("api", "v1", "playlists", playlist, "follow", "refresh"),
                Refresh(requestId = request)
            )
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) throw Problem.Busy
            throw error
        }
    }

    suspend fun resume(playlist: String, follow: Follow, device: String) {
        val review = follow.review ?: return
        val change = ResumeChange(
            id = UUID.randomUUID().toString().lowercase(),
            action = Resume(
                playlistId = playlist,
                expectedGeneration = follow.generation,
                installationRevision = review.installationRevision,
                serviceRevision = review.serviceRevision
            )
        )
        val receipt = api.post<ResumeBatch, Likes.Receipt>(
            listOf("api", "v1", "sync"),
            ResumeBatch(deviceId = device, operations = listOf(change))
        )
        if (receipt.acknowledged.none { it.lowercase() == change.id }) {
            throw Likes.Problem.NotAcknowledged
        }
    }
}
