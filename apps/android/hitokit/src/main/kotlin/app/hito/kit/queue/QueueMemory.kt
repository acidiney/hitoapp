package app.hito.kit.queue

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import app.hito.kit.playback.KeyValueStore
import kotlin.math.min
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class StoredQueue(
    val ids: List<String>,
    val index: Int,
    val position: Double,
    val context: String,
    val heard: List<String> = emptyList()
) {
    data class Restored(
        val tracks: List<Track>,
        val index: Int,
        val position: Double,
        val context: String,
        val heard: List<String> = emptyList()
    )

    fun restore(found: List<Track>): Restored? {
        val byId = LinkedHashMap<String, Track>()
        for (track in found) {
            byId.putIfAbsent(track.id, track)
        }
        val tracks = ArrayList<Track>()
        var current: Int? = null
        var before = 0
        for ((at, id) in ids.withIndex()) {
            val track = byId[id]
            if (track == null) {
                if (at < index) before += 1
                continue
            }
            if (at == index) current = tracks.size
            tracks.add(track)
        }
        val place = current ?: min(index - before, tracks.size - 1)
        if (place < 0 || tracks.isEmpty()) return null
        val length = tracks[place].durationMs.toDouble() / 1000.0
        val resumed = when {
            current == null -> 0.0
            length > 0.0 -> min(position, length)
            else -> position
        }
        return Restored(
            tracks = tracks,
            index = place,
            position = resumed,
            context = context,
            heard = heard.filter { it in byId }
        )
    }
}

class QueueMemory(
    private val store: KeyValueStore,
    account: String
) {
    private val key: String = "app.hito.queue.v1.$account"

    fun save(
        ids: List<String>,
        index: Int,
        position: Double,
        context: String,
        heard: List<String> = emptyList()
    ) {
        if (index !in ids.indices) {
            forget()
            return
        }
        val first = maxOf(0, index - LOOKBEHIND)
        val end = min(ids.size, first + LIMIT)
        val window = ids.subList(first, end).toList()
        val kept = window.toSet()
        val stored = StoredQueue(
            ids = window,
            index = index - first,
            position = if (position.isFinite()) position else 0.0,
            context = context,
            heard = heard.filter { it in kept }
        )
        val encoded = runCatching { json.encodeToString(StoredQueue.serializer(), stored) }.getOrNull() ?: return
        store.putString(key, encoded)
    }

    fun load(): StoredQueue? {
        val data = store.getString(key) ?: return null
        val stored = runCatching { json.decodeFromString(StoredQueue.serializer(), data) }.getOrNull() ?: return null
        if (stored.index !in stored.ids.indices) return null
        return stored
    }

    fun forget() {
        store.remove(key)
    }

    companion object {
        const val LIMIT: Int = 500
        const val LOOKBEHIND: Int = 50
        private val json: Json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private data class RecordingLookupBody(
    @SerialName("recording_ids") val recordingIds: List<String>
)

suspend fun Library.lookup(ids: List<String>): List<Track> =
    api.post(listOf("api", "v1", "recordings", "lookup"), RecordingLookupBody(recordingIds = ids))
