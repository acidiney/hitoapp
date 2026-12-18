package app.hito.kit.media

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import app.hito.kit.library.Track
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.roundToInt

class Podcasts(private val api: HitoAPI) {
    sealed class Problem : Exception() {
        data object Rejected : Problem()
        data object Mismatched : Problem()
    }

    @Serializable
    data class Subscription(
        @SerialName("subscription_id") val id: String,
        val title: String? = null,
        @SerialName("refresh_pending") val refreshPending: Boolean,
        @SerialName("refresh_failed") val refreshFailed: Boolean,
        @SerialName("last_refreshed_at") internal val lastRefreshedAt: Long? = null
    ) {
        val name: String
            get() = title?.takeIf { it.isNotEmpty() } ?: "Untitled podcast"

        val status: String?
            get() {
                if (refreshPending) return "Checking feed…"
                if (refreshFailed) return "Last feed check failed"
                if (lastRefreshedAt == null) return "Not checked yet"
                return null
            }
    }

    sealed interface State {
        data class New(val text: String) : State
        data class Remaining(val text: String, val fraction: Double) : State
        data object Played : State

        val label: String
            get() = when (this) {
                is New -> text
                is Remaining -> text
                is Played -> "Played"
            }
    }

    data class Episode(
        val track: Track,
        val positionMs: Int
    ) {
        val id: String
            get() = track.id

        val state: State
            get() {
                val duration = track.durationMs
                if (positionMs <= 0) {
                    return State.New(if (duration > 0) "New · ${long(duration)}" else "New")
                }
                if (duration > 0 && positionMs >= duration - 1500) {
                    return State.Played
                }
                val left = if (duration > 0) duration - positionMs else 0
                return State.Remaining(
                    if (left > 0) "${long(left)} left" else "In progress",
                    if (duration > 0) positionMs.toDouble() / duration.toDouble() else 0.0
                )
            }

        companion object {
            fun long(milliseconds: Int): String {
                val minutes = max(0, (milliseconds.toDouble() / 60000.0).roundToInt())
                return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
            }
        }
    }

    data class EpisodePage(
        val episodes: List<Episode>,
        val next: String?,
        val total: Int
    ) {
        val lead: Episode?
            get() = episodes.firstOrNull { it.state is State.Remaining } ?: episodes.firstOrNull()

        val leadLabel: String?
            get() {
                val first = lead ?: return null
                return if (first.state is State.Remaining) "Continue · ${first.state.label}" else "Play latest"
            }
    }

    @Serializable
    internal data class Wire(
        val items: List<Item>,
        val total: Int,
        @SerialName("next_cursor") val nextCursor: String? = null
    ) {
        @Serializable
        data class Item(val recording: Track)
    }

    @Serializable
    internal data class Saved(
        @SerialName("recording_id") val recordingId: String,
        @SerialName("position_ms") val positionMs: Int
    )

    @Serializable
    internal data class SavedRequest(
        @SerialName("recording_ids") val recordingIds: List<String>
    )

    @Serializable
    internal data class Subscribe(
        @SerialName("request_id") val requestId: String,
        @SerialName("feed_url") val feedUrl: String
    )

    @Serializable
    internal data class Command(
        @SerialName("request_id") val requestId: String
    )

    @Serializable
    internal data class Receipt(
        @SerialName("request_id") val requestId: String,
        @SerialName("subscription_id") val subscriptionId: String
    )

    suspend fun subscriptions(): List<Subscription> =
        api.get(listOf("api", "v1", "podcasts"))

    suspend fun subscribe(feed: String, request: String): String {
        val receipt = try {
            api.post<Subscribe, Receipt>(
                listOf("api", "v1", "podcasts"),
                Subscribe(requestId = request, feedUrl = feed.trim { it.isWhitespace() })
            )
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 400 || error.status == 422) throw Problem.Rejected
            throw error
        }
        if (receipt.requestId != request) throw Problem.Mismatched
        return receipt.subscriptionId
    }

    suspend fun episodes(subscription: String, after: String?): EpisodePage {
        val query = mutableListOf(QueryParam("limit", PAGE_SIZE.toString()))
        if (after != null) query.add(QueryParam("after", after))
        val wire = api.get<Wire>(listOf("api", "v1", "podcasts", subscription, "episodes"), query)
        val tracks = wire.items.map { it.recording }
        val saved = if (tracks.isEmpty()) {
            emptyList()
        } else {
            api.post<SavedRequest, List<Saved>>(
                listOf("api", "v1", "recordings", "progress"),
                SavedRequest(recordingIds = tracks.map { it.id })
            )
        }
        val positions = mutableMapOf<String, Int>()
        for (entry in saved) {
            if (entry.recordingId !in positions) {
                positions[entry.recordingId] = entry.positionMs
            }
        }
        return EpisodePage(
            episodes = tracks.map { Episode(track = it, positionMs = positions[it.id] ?: 0) },
            next = wire.nextCursor,
            total = wire.total
        )
    }

    suspend fun refresh(subscription: String, request: String) {
        val receipt = api.post<Command, Receipt>(
            listOf("api", "v1", "podcasts", subscription, "refresh"),
            Command(requestId = request)
        )
        if (receipt.requestId != request) throw Problem.Mismatched
    }

    suspend fun unsubscribe(subscription: String, request: String) {
        val receipt = api.post<Command, Receipt>(
            listOf("api", "v1", "podcasts", subscription, "unsubscribe"),
            Command(requestId = request)
        )
        if (receipt.requestId != request) throw Problem.Mismatched
    }

    companion object {
        internal const val PAGE_SIZE: Int = 50
    }
}
