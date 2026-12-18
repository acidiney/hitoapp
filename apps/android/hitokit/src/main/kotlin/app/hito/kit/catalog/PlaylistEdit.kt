package app.hito.kit.catalog

import app.hito.kit.library.Likes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

class PlaylistDraft(
    var name: String,
    entries: List<Slot>
) {
    data class Slot(
        val id: String,
        val position: Int
    )

    sealed interface Change {
        data class Rename(val name: String) : Change
        data class Remove(val entry: String) : Change
        data class Move(val entry: String, val to: Int) : Change
    }

    internal data class Step(
        val id: String,
        val delta: Int
    )

    private val savedName: String = name
    private val saved: List<Slot> = entries
    private var steps: List<Step> = emptyList()
    private val _removed: MutableList<String> = mutableListOf()

    val removed: List<String>
        get() = _removed.toList()

    private val kept: List<Slot>
        get() = saved.filter { it.id !in _removed }

    private val ordered: Pair<List<Slot>, List<Slot>>
        get() = apply(kept, steps.filter { it.id !in _removed }) ?: (kept to emptyList())

    val entries: List<String>
        get() = ordered.first.map { it.id }

    fun remove(entry: String) {
        if (saved.any { it.id == entry } && entry !in _removed) {
            _removed.add(entry)
        }
    }

    fun move(entry: String, by: Int): Boolean {
        val next = steps + Step(id = entry, delta = by)
        if (apply(kept, next.filter { it.id !in _removed }) == null) return false
        steps = next
        return true
    }

    val changes: List<Change>
        get() {
            val result = mutableListOf<Change>()
            val trimmed = name.trim { it.isWhitespace() }
            if (trimmed != savedName && trimmed.isNotEmpty()) {
                result.add(Change.Rename(trimmed))
            }
            for (entry in _removed) {
                result.add(Change.Remove(entry))
            }
            for (slot in ordered.second) {
                result.add(Change.Move(slot.id, to = slot.position))
            }
            return result
        }

    companion object {
        internal const val LARGEST_REORDER: Int = 200

        internal fun reorder(slots: List<Slot>, id: String, delta: Int): List<Slot>? {
            val from = slots.indexOfFirst { it.id == id }
            if (from < 0) return emptyList()
            val to = from + delta
            if (to !in slots.indices) return emptyList()
            val order = slots.map { it.id }.toMutableList()
            val tmp = order[from]
            order[from] = order[to]
            order[to] = tmp
            var low = minOf(from, to)
            var high = maxOf(from, to)
            while (low > 0 && slots[low - 1].position == slots[low].position) low -= 1
            while (high < slots.size - 1 && slots[high + 1].position == slots[high].position) high += 1
            val next = mutableListOf<Pair<String, Int>>()
            val distinctRangePositions = (low..high).map { slots[it].position }.toSet().size
            if (distinctRangePositions == high - low + 1) {
                for (index in low..high) {
                    next.add(order[index] to slots[index].position)
                }
            } else {
                var position = slots[low].position
                for (index in low..high) {
                    next.add(order[index] to position)
                    position += 1
                }
                for (index in (high + 1) until maxOf(high + 1, slots.size)) {
                    if (slots[index].position >= position) break
                    next.add(order[index] to position)
                    position += 1
                    if (next.size > LARGEST_REORDER) return null
                }
            }
            val current = slots.associate { it.id to it.position }
            val moves = next.filter { current[it.first] != it.second }.map { Slot(id = it.first, position = it.second) }
            return if (moves.size > LARGEST_REORDER) null else moves
        }

        internal fun apply(slots: List<Slot>, steps: List<Step>): Pair<List<Slot>, List<Slot>>? {
            var working = slots
            for (step in steps) {
                val moves = reorder(working, step.id, step.delta) ?: return null
                if (moves.isEmpty()) continue
                val from = working.indexOfFirst { it.id == step.id }
                if (from < 0) continue
                val mutable = working.toMutableList()
                val tmp = mutable[from]
                mutable[from] = mutable[from + step.delta]
                mutable[from + step.delta] = tmp
                val positions = moves.associate { it.id to it.position }
                working = mutable.map { slot ->
                    positions[slot.id]?.let { Slot(id = slot.id, position = it) } ?: slot
                }
            }
            val original = slots.associate { it.id to it.position }
            return working to working.filter { original[it.id] != it.position }
        }
    }
}

@Serializable
internal data class PlaylistEditAction(
    val kind: String,
    @SerialName("playlist_id") val playlistId: String,
    val name: String? = null,
    @SerialName("entry_id") val entryId: String? = null,
    val position: Int? = null
)

@Serializable
internal data class PlaylistEditChange(
    val id: String,
    val action: PlaylistEditAction
)

@Serializable
internal data class PlaylistEditBatch(
    @SerialName("device_id") val deviceId: String,
    val operations: List<PlaylistEditChange>
)

private suspend fun Playlists.sendEdits(edits: List<PlaylistEditAction>, device: String) {
    val changes = edits.map { PlaylistEditChange(id = UUID.randomUUID().toString().lowercase(), action = it) }
    val receipt = api.post<PlaylistEditBatch, Likes.Receipt>(
        listOf("api", "v1", "sync"),
        PlaylistEditBatch(deviceId = device, operations = changes)
    )
    val acknowledged = receipt.acknowledged.map { it.lowercase() }.toSet()
    if (!changes.all { it.id in acknowledged }) {
        throw Likes.Problem.NotAcknowledged
    }
}

suspend fun Playlists.apply(changes: List<PlaylistDraft.Change>, to: String, device: String) {
    if (changes.isEmpty()) return
    sendEdits(
        changes.map { change ->
            when (change) {
                is PlaylistDraft.Change.Rename -> PlaylistEditAction(
                    kind = "playlist_rename",
                    playlistId = to,
                    name = change.name
                )
                is PlaylistDraft.Change.Remove -> PlaylistEditAction(
                    kind = "entry_remove",
                    playlistId = to,
                    entryId = change.entry
                )
                is PlaylistDraft.Change.Move -> PlaylistEditAction(
                    kind = "entry_move",
                    playlistId = to,
                    entryId = change.entry,
                    position = change.to
                )
            }
        },
        device = device
    )
}

suspend fun Playlists.create(named: String, device: String): String {
    val id = UUID.randomUUID().toString().lowercase()
    sendEdits(
        listOf(
            PlaylistEditAction(
                kind = "playlist_create",
                playlistId = id,
                name = named.trim { it.isWhitespace() }
            )
        ),
        device = device
    )
    return id
}

suspend fun Playlists.delete(playlist: String, device: String) {
    sendEdits(
        listOf(
            PlaylistEditAction(
                kind = "playlist_delete",
                playlistId = playlist
            )
        ),
        device = device
    )
}
