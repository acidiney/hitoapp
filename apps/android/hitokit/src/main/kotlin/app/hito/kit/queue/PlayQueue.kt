package app.hito.kit.queue

import app.hito.kit.catalog.Playlist
import app.hito.kit.library.Track
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class PlayQueue {
    enum class RepeatMode {
        OFF,
        LIST,
        TRACK
    }

    data class Removed(
        val track: Track,
        val queued: Boolean,
        val index: Int
    )

    class FailureWalk {
        private var remaining: Int? = null

        fun advanceAfterFailure(queue: PlayQueue): Track? {
            if (queue.repeatMode == RepeatMode.TRACK) return null
            if (remaining == null) {
                val currentIsListed = queue.position in queue.list.indices &&
                    queue.list[queue.position].id == queue.current?.id
                remaining = queue.list.size + queue.queued.size - (if (currentIsListed) 1 else 0)
            }
            val left = remaining ?: return null
            if (left <= 0) return null
            val next = queue.advance() ?: return null
            remaining = left - 1
            return next
        }

        fun reset() {
            remaining = null
        }
    }

    var list: List<Track> = emptyList()
        private set

    var position: Int = 0
        private set

    var queued: List<Track> = emptyList()
        private set

    var current: Track? = null
        private set

    var context: String? = null
        private set

    var playlist: Playlist? = null
        private set

    var shuffled: Boolean = false
        private set

    var heard: List<String> = emptyList()
        private set

    var repeatMode: RepeatMode = RepeatMode.OFF

    private var original: List<Track> = emptyList()

    val upNext: List<Track>
        get() = if (position + 1 < list.size) list.subList(position + 1, list.size) else emptyList()

    val following: Track?
        get() {
            if (repeatMode == RepeatMode.TRACK) return current
            queued.firstOrNull()?.let { return it }
            if (position + 1 < list.size) return list[position + 1]
            return if (repeatMode == RepeatMode.LIST) list.firstOrNull() else null
        }

    val played: List<Track>
        get() = list.take(position)

    val upcoming: List<Track>
        get() {
            if (repeatMode == RepeatMode.TRACK) return emptyList()
            return queued + upNext + (if (repeatMode == RepeatMode.LIST) played else emptyList())
        }

    val hasNext: Boolean
        get() = queued.isNotEmpty() || upNext.isNotEmpty() || (repeatMode == RepeatMode.LIST && list.isNotEmpty())

    fun jump(toId: String): Track? {
        val queuedIndex = queued.indexOfFirst { it.id == toId }
        if (queuedIndex >= 0) {
            val mutable = queued.toMutableList()
            val target = mutable.removeAt(queuedIndex)
            queued = mutable
            current = target
            markHeard()
            return current
        }
        val listIndex = list.indexOfFirst { it.id == toId }
        if (listIndex < 0) return null
        if (shuffled && listIndex < position) {
            val reordered = list.toMutableList()
            reordered.add(position, reordered.removeAt(listIndex))
            list = reordered
        } else {
            position = listIndex
        }
        current = list[position]
        markHeard()
        return current
    }

    fun start(
        tracks: List<Track>,
        at: Int,
        from: String,
        playlist: Playlist? = null,
        heard: List<String> = emptyList()
    ) {
        list = tracks.toList()
        original = list
        position = if (at in tracks.indices) at else 0
        queued = emptyList()
        shuffled = false
        current = list.getOrNull(position)
        context = from
        this.playlist = playlist
        this.heard = heard
        markHeard()
    }

    private fun markHeard() {
        val playing = current?.id ?: return
        heard = heard.filter { it != playing } + playing
    }

    fun setShuffle(on: Boolean, random: Random = Random) {
        if (current == null) return
        if (on == shuffled || position !in list.indices) return
        shuffled = on
        if (on) {
            original = list
            val place = list[position]
            val order = heard.withIndex().associate { (index, id) -> id to index }
            val others = list.toMutableList().apply { removeAt(position) }
            val (before, after) = others.partition { it.id in order }
            val played = before.sortedBy { order.getValue(it.id) }
            list = played + place + after.shuffled(random)
            position = played.size
        } else {
            val playing = list[position]
            list = original
            val restored = list.indexOfFirst { it.id == playing.id }
            position = if (restored >= 0) restored else 0
        }
    }

    fun playNext(track: Track) {
        queued = queued + track
    }

    fun advance(): Track? {
        if (repeatMode == RepeatMode.TRACK && current != null) return current
        if (queued.isNotEmpty()) {
            val next = queued.first()
            queued = queued.drop(1)
            current = next
            markHeard()
            return current
        }
        if (position + 1 < list.size) {
            position += 1
        } else if (repeatMode == RepeatMode.LIST && list.isNotEmpty()) {
            position = 0
            heard = emptyList()
        } else {
            return null
        }
        current = list[position]
        markHeard()
        return current
    }

    fun preceding(atSeconds: Double): Track? {
        if (atSeconds > RESTARTS_AFTER || position <= 0) return null
        return list[position - 1]
    }

    fun back(): Track? {
        if (position <= 0) return null
        position -= 1
        current = list[position]
        markHeard()
        return current
    }

    fun clearUpcoming() {
        queued = emptyList()
        list = list.take(position + 1)
        original = list
    }

    fun move(upcomingId: String, byOffset: Int) {
        val queuedIndex = queued.indexOfFirst { it.id == upcomingId }
        if (queuedIndex >= 0) {
            val target = min(max(queuedIndex + byOffset, 0), queued.size - 1)
            val mutable = queued.toMutableList()
            val item = mutable[queuedIndex]
            mutable[queuedIndex] = mutable[target]
            mutable[target] = item
            queued = mutable
            return
        }
        val listIndex = ((position + 1) until list.size).firstOrNull { list[it].id == upcomingId } ?: return
        val target = min(max(listIndex + byOffset, position + 1), list.size - 1)
        val mutable = list.toMutableList()
        val item = mutable[listIndex]
        mutable[listIndex] = mutable[target]
        mutable[target] = item
        list = mutable
    }

    fun remove(upcomingId: String): Removed? {
        val queuedIndex = queued.indexOfFirst { it.id == upcomingId }
        if (queuedIndex >= 0) {
            val mutable = queued.toMutableList()
            val removed = mutable.removeAt(queuedIndex)
            queued = mutable
            return Removed(track = removed, queued = true, index = queuedIndex)
        }
        val listIndex = ((position + 1) until list.size).firstOrNull { list[it].id == upcomingId } ?: return null
        original = original.filter { it.id != upcomingId }
        val mutable = list.toMutableList()
        val removed = mutable.removeAt(listIndex)
        list = mutable
        return Removed(track = removed, queued = false, index = listIndex)
    }

    fun restore(removed: Removed) {
        if (removed.queued) {
            val mutable = queued.toMutableList()
            mutable.add(min(removed.index, mutable.size), removed.track)
            queued = mutable
        } else {
            val mutable = list.toMutableList()
            mutable.add(min(max(removed.index, position + 1), mutable.size), removed.track)
            list = mutable
            if (!shuffled) {
                original = list
            } else {
                original = original + removed.track
            }
        }
    }

    companion object {
        const val RESTARTS_AFTER: Double = 3.0
    }
}
