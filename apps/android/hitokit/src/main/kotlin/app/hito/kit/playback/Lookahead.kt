package app.hito.kit.playback

class Lookahead {
    sealed interface Miss {
        data class NoSource(val retryable: Boolean) : Miss
        data object Inconclusive : Miss

        companion object {
            fun from(error: Throwable): Miss = when (error) {
                is Playback.Problem.NotFound -> NoSource(retryable = error.retryable)
                is Playback.Problem.NoReadySource -> NoSource(retryable = false)
                else -> Inconclusive
            }
        }
    }

    enum class Move {
        ENDED,
        CHOSEN
    }

    private val retried = HashSet<String>()
    private val unplayable = HashSet<String>()
    private val inconclusive = HashSet<String>()

    fun target(upcoming: List<String>): String? {
        val first = upcoming.firstOrNull { !unplayable.contains(it) } ?: return null
        if (inconclusive.contains(first)) return null
        return first
    }

    fun missed(id: String, miss: Miss): Double? {
        when (miss) {
            is Miss.NoSource -> {
                if (miss.retryable && !retried.contains(id)) {
                    retried.add(id)
                    val passes = RetryPasses()
                    return passes.next()?.wait
                }
                unplayable.add(id)
            }
            Miss.Inconclusive -> {
                inconclusive.add(id)
            }
        }
        return null
    }

    fun found(id: String) {
        retried.remove(id)
        unplayable.remove(id)
        inconclusive.remove(id)
    }

    fun passing(upcoming: List<String>, on: Move): Int {
        if (on != Move.ENDED) return 0
        var count = 0
        for (id in upcoming) {
            if (!unplayable.contains(id)) break
            count += 1
        }
        return count
    }

    companion object {
        fun notice(titles: List<String>): String = when (titles.size) {
            1 -> "${titles[0]} has no source that plays right now."
            2 -> "${titles[0]} and ${titles[1]} have no source that plays right now."
            else -> "${titles[0]} and ${titles.size - 1} more tracks have no source that plays right now."
        }
    }
}
