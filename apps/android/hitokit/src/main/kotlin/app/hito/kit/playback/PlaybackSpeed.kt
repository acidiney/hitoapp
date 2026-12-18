package app.hito.kit.playback

import kotlin.math.round

object PlaybackSpeed {
    val choices: List<Double> = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

    fun label(speed: Double): String {
        val whole = round(speed) == speed
        val text = if (whole) speed.toInt().toString() else speed.toString()
        return "${text}×"
    }
}
