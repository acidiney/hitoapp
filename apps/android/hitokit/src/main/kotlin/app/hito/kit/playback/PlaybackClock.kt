package app.hito.kit.playback

import kotlin.math.abs

object PlaybackClock {
    private const val TOLERANCE: Double = 0.15

    private fun close(value: Double, listed: Double): Boolean =
        abs(value - listed) <= listed * TOLERANCE

    fun length(stream: Double, listed: Double): Double {
        if (listed <= 0.0) return stream
        if (close(stream, listed)) return stream
        if (close(stream / 2.0, listed)) return stream / 2.0
        return listed
    }

    fun pastTheEnd(position: Double, length: Double, stream: Double): Boolean =
        stream > length + 1.0 && position >= length
}
