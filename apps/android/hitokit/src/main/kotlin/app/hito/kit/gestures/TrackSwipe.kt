package app.hito.kit.gestures

import kotlin.math.abs

class TrackSwipe(
    val hasNext: Boolean,
    val hasPrevious: Boolean
) {
    enum class Turn {
        NEXT,
        PREVIOUS
    }

    var translation: Double = 0.0
        private set

    fun drag(x: Double) {
        translation = x
    }

    val slides: Boolean
        get() = if (translation < 0.0) hasNext else hasPrevious

    val offset: Double
        get() = if (slides) translation else translation * EDGE_RESISTANCE

    fun turn(velocity: Double, width: Double): Turn? {
        if (translation == 0.0) return null
        val forward = translation < 0.0
        val distance = abs(translation)
        val speed = if (forward) -velocity else velocity
        if (speed <= -PUSH_BACK_SPEED) return null
        val far = distance >= width * TURNING_SHARE || (speed >= FLICK_SPEED && distance >= FLICK_DISTANCE)
        if (!far) return null
        if (forward) return if (hasNext) Turn.NEXT else null
        return Turn.PREVIOUS
    }

    companion object {
        const val TURNING_SHARE: Double = 0.3
        const val FLICK_SPEED: Double = 600.0
        const val FLICK_DISTANCE: Double = 40.0
        const val PUSH_BACK_SPEED: Double = 300.0
        const val EDGE_RESISTANCE: Double = 0.2
    }
}
