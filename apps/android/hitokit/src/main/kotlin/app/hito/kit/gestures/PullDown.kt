package app.hito.kit.gestures

import kotlin.math.abs
import kotlin.math.max

class PullDown {
    enum class Axis {
        VERTICAL,
        HORIZONTAL
    }

    var axis: Axis? = null
        private set

    var offset: Double = 0.0
        private set

    fun drag(x: Double, y: Double) {
        if (axis == null && max(abs(x), abs(y)) >= DIRECTION_DISTANCE) {
            axis = if (abs(y) > abs(x)) Axis.VERTICAL else Axis.HORIZONTAL
        }
        offset = if (axis == Axis.VERTICAL) max(y, 0.0) else 0.0
    }

    fun closes(velocity: Double, height: Double): Boolean {
        if (axis != Axis.VERTICAL || offset <= 0.0 || velocity <= PUSH_BACK_SPEED) return false
        if (offset >= height * CLOSING_SHARE) return true
        return velocity >= FLICK_SPEED && offset >= FLICK_DISTANCE
    }

    companion object {
        const val DIRECTION_DISTANCE: Double = 10.0
        const val CLOSING_SHARE: Double = 0.25
        const val FLICK_SPEED: Double = 800.0
        const val FLICK_DISTANCE: Double = 24.0
        const val PUSH_BACK_SPEED: Double = -300.0
    }
}
