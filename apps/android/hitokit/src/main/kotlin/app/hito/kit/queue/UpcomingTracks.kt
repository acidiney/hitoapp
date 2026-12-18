package app.hito.kit.queue

import app.hito.kit.api.HitoAPI
import app.hito.kit.playback.ElapsedTime
import app.hito.kit.playback.KeyValueStore
import java.util.Locale
import java.util.UUID
import kotlin.math.round
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@ConsistentCopyVisibility
data class Announcement private constructor(
    val current: String?,
    val upcoming: List<String>
) {
    companion object {
        const val LIMIT: Int = 2
        val STOPPED: Announcement = Announcement(current = null, upcoming = emptyList())

        operator fun invoke(current: String?, upcoming: List<String>): Announcement =
            Announcement(current = current, upcoming = upcoming.take(LIMIT))

        operator fun invoke(queue: PlayQueue, playing: Boolean): Announcement {
            val active = if (playing) queue.current else null
            if (active == null) return STOPPED
            return invoke(current = active.id, upcoming = queue.upcoming.map { it.id })
        }
    }
}

class AnnouncementPace {
    sealed interface Outcome {
        data object Delivered : Outcome
        data class Limited(val retryAfter: Duration?) : Outcome
        data object Rejected : Outcome
        data object Unsupported : Outcome
        data object Failed : Outcome
    }

    private var wanted: Announcement = Announcement.STOPPED
    private var changedAt: ElapsedTime? = null
    private var announced: Announcement = Announcement.STOPPED
    private var sending: Announcement? = null
    private var earliest: ElapsedTime? = null
    private var blocked: ElapsedTime? = null
    private var unsupported: Boolean = false
    private var stopAfterFlight: Boolean = false

    val due: ElapsedTime?
        get() {
            if (unsupported || sending != null || wanted == announced) return null
            val changed = changedAt ?: return null
            return listOfNotNull(earliest, blocked).fold(changed + SETTLE) { acc, time ->
                if (time > acc) time else acc
            }
        }

    fun want(next: Announcement, at: ElapsedTime) {
        if (next == wanted) return
        wanted = next
        changedAt = at
    }

    fun take(at: ElapsedTime): Announcement? {
        val currentDue = due ?: return null
        if (at < currentDue) return null
        sending = wanted
        earliest = at + SPACING
        return wanted
    }

    fun flush(last: Announcement, at: ElapsedTime): Announcement? {
        want(last, at = at)
        if (unsupported) return null
        if (sending != null) {
            stopAfterFlight = last == Announcement.STOPPED
            return null
        }
        if (wanted == announced) return null
        val currentBlocked = blocked
        if (currentBlocked != null && at < currentBlocked) return null
        stopAfterFlight = false
        sending = wanted
        earliest = at + SPACING
        return wanted
    }

    fun finished(outcome: Outcome, at: ElapsedTime): Announcement? {
        val sent = sending ?: return null
        sending = null
        when (outcome) {
            Outcome.Delivered, Outcome.Rejected -> {
                announced = sent
            }
            is Outcome.Limited -> {
                blocked = at + (outcome.retryAfter ?: LIMITED_WAIT)
            }
            Outcome.Unsupported -> {
                unsupported = true
            }
            Outcome.Failed -> {
                blocked = at + FAILURE_WAIT
            }
        }
        if (!stopAfterFlight) return null
        if (unsupported) {
            stopAfterFlight = false
            return null
        }
        val currentBlocked = blocked
        if (currentBlocked != null && at < currentBlocked) return null
        stopAfterFlight = false
        if (wanted != Announcement.STOPPED || announced == Announcement.STOPPED) return null
        sending = Announcement.STOPPED
        earliest = at + SPACING
        return Announcement.STOPPED
    }

    companion object {
        val SETTLE: Duration = 1.seconds
        val SPACING: Duration = 2.seconds
        val LIMITED_WAIT: Duration = 60.seconds
        val FAILURE_WAIT: Duration = 30.seconds
    }
}

class UpcomingTracks(
    private val api: HitoAPI,
    private val client: String
) {
    @Serializable
    private data class Body(
        val client: String,
        val current: String?,
        @SerialName("recording_ids") val recordingIds: List<String>
    )

    suspend fun announce(announcement: Announcement): AnnouncementPace.Outcome {
        val body = Body(
            client = client,
            current = announcement.current,
            recordingIds = announcement.upcoming
        )
        val response = try {
            api.answer("POST", listOf("api", "v1", "playback", "upcoming"), body)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return AnnouncementPace.Outcome.Failed
        }
        return when (response.statusCode) {
            in 200..299 -> AnnouncementPace.Outcome.Delivered
            429 -> {
                val wait = response.headers["Retry-After"]?.toLongOrNull()?.seconds
                AnnouncementPace.Outcome.Limited(retryAfter = wait)
            }
            404, 405 -> AnnouncementPace.Outcome.Unsupported
            400, 413, 415, 422 -> AnnouncementPace.Outcome.Rejected
            else -> AnnouncementPace.Outcome.Failed
        }
    }

    companion object {
        private fun tagKey(account: String): String = "app.hito.upcoming-client.$account"

        fun clearClientTag(store: KeyValueStore, account: String) {
            store.remove(tagKey(account))
        }

        fun clientTag(store: KeyValueStore, account: String): String {
            store.getString(tagKey(account))?.let { return it }
            val made = "android-${UUID.randomUUID().toString().lowercase()}"
            store.putString(tagKey(account), made)
            return made
        }
    }
}

data class KeepPlayedTracks(
    val on: Boolean,
    val usedBytes: Long,
    val budgetBytes: Long
) {
    val space: String
        get() {
            if (budgetBytes <= 0L) return "Your administrator has set no space for played tracks."
            return "${size(usedBytes)} of ${size(budgetBytes)}"
        }

    companion object {
        internal fun size(bytes: Long): String {
            val gibibyte = 1024.0 * 1024.0 * 1024.0
            val value = bytes.toDouble()
            if (value < gibibyte) {
                return "${round(value / (1024.0 * 1024.0)).roundToLong()} MiB"
            }
            val tenths = round(value / gibibyte * 10.0) / 10.0
            return if (tenths == round(tenths)) {
                "${tenths.roundToLong()} GiB"
            } else {
                String.format(Locale.US, "%.1f GiB", tenths)
            }
        }
    }
}

class AutomaticCopies(
    private val api: HitoAPI
) {
    @Serializable
    private data class Wire(
        @SerialName("keep_played_tracks") val keepPlayedTracks: Boolean,
        @SerialName("used_bytes") val usedBytes: Long,
        @SerialName("budget_bytes") val budgetBytes: Long
    ) {
        val setting: KeepPlayedTracks
            get() = KeepPlayedTracks(on = keepPlayedTracks, usedBytes = usedBytes, budgetBytes = budgetBytes)
    }

    @Serializable
    private data class Preference(
        @SerialName("keep_played_tracks") val keepPlayedTracks: Boolean
    )

    suspend fun load(): KeepPlayedTracks? =
        try {
            api.get<Wire>(PATH).setting
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) null else throw error
        }

    suspend fun set(on: Boolean): KeepPlayedTracks =
        api.put<Preference, Wire>(PATH, Preference(keepPlayedTracks = on)).setting

    companion object {
        private val PATH: List<String> = listOf("api", "v1", "account", "automatic-copies")
    }
}
