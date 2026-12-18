package app.hito.kit.playback

import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

@JvmInline
value class ElapsedTime(val duration: Duration) : Comparable<ElapsedTime> {
    operator fun plus(other: Duration): ElapsedTime = ElapsedTime(duration + other)

    operator fun minus(other: ElapsedTime): Duration = duration - other.duration

    override fun compareTo(other: ElapsedTime): Int = duration.compareTo(other.duration)

    companion object {
        fun now(): ElapsedTime = ElapsedTime(System.nanoTime().nanoseconds)
    }
}

class StallWatch {
    enum class Engine {
        PLAYING,
        WAITING,
        STOPPED
    }

    enum class Step {
        REBUILD,
        NEXT_SOURCE,
        GIVE_UP
    }

    enum class Reach {
        ANSWERED,
        UNREACHABLE
    }

    var engine: Engine = Engine.STOPPED
        private set

    var due: ElapsedTime? = null
        private set

    private var rebuilt: Boolean = false
    private var playingSince: ElapsedTime? = null
    private var unreachableSince: ElapsedTime? = null

    val buffering: Boolean
        get() = engine == Engine.WAITING

    fun rate(atSpeed: Double): Double =
        if (engine == Engine.PLAYING) atSpeed else 0.0

    fun observe(next: Engine, at: ElapsedTime) {
        when (next) {
            Engine.PLAYING -> {
                if (engine != Engine.PLAYING) playingSince = at
                due = null
                unreachableSince = null
            }
            Engine.WAITING -> {
                if (engine == Engine.WAITING) return
                val since = playingSince
                if (since != null && at - since >= DEADLINE) {
                    rebuilt = false
                }
                playingSince = null
                due = at + DEADLINE
            }
            Engine.STOPPED -> {
                playingSince = null
                due = null
                unreachableSince = null
            }
        }
        engine = next
    }

    fun step(at: ElapsedTime): Step? {
        val currentDue = due ?: return null
        if (at < currentDue) return null
        return escalate(at)
    }

    fun failed(at: ElapsedTime): Step {
        engine = Engine.WAITING
        playingSince = null
        return escalate(at)
    }

    fun rebuilt(reach: Reach, at: ElapsedTime) {
        when (reach) {
            Reach.ANSWERED -> {
                unreachableSince = null
            }
            Reach.UNREACHABLE -> {
                rebuilt = false
                if (unreachableSince == null) {
                    unreachableSince = at
                }
            }
        }
        due = at + DEADLINE
    }

    private fun escalate(at: ElapsedTime): Step {
        due = at + DEADLINE
        val unreachable = unreachableSince
        if (unreachable != null && at - unreachable >= SERVER_WAIT) {
            return Step.GIVE_UP
        }
        if (rebuilt) {
            return Step.NEXT_SOURCE
        }
        rebuilt = true
        return Step.REBUILD
    }

    companion object {
        val DEADLINE: Duration = 15.seconds
        val SERVER_WAIT: Duration = 120.seconds

        fun pausedItem(readyToPlay: Boolean, handoffPending: Boolean): Engine =
            if (readyToPlay && !handoffPending) Engine.STOPPED else Engine.WAITING
    }
}
