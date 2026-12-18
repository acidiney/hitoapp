package app.hito.kit.playback

class PlaybackInterruption {
    enum class Event {
        BEGAN,
        ENDED
    }

    enum class Decision {
        IGNORED,
        HOLD,
        RESUME
    }

    private var playbackRequested: Boolean = false
    private var interrupted: Boolean = false

    val mayPlay: Boolean
        get() = playbackRequested && !interrupted

    val isInterrupted: Boolean
        get() = interrupted

    val hasPlaybackIntent: Boolean
        get() = playbackRequested

    fun canReconcilePlayingState(engineIsPlaying: Boolean): Boolean =
        mayPlay && engineIsPlaying

    fun shouldPlayHandoff(ended: Boolean, wasPlaying: Boolean): Boolean =
        mayPlay && (ended || wasPlaying)

    fun requestPlay() {
        playbackRequested = true
        interrupted = false
    }

    fun requestPause() {
        playbackRequested = false
    }

    fun invalidate() {
        playbackRequested = false
        interrupted = false
    }

    fun handle(event: Event?, shouldResume: Boolean = false): Decision {
        if (event == null) return Decision.IGNORED
        return when (event) {
            Event.BEGAN -> {
                if (interrupted) return Decision.IGNORED
                interrupted = true
                Decision.HOLD
            }
            Event.ENDED -> {
                if (!interrupted) return Decision.IGNORED
                interrupted = false
                if (!shouldResume || !playbackRequested) {
                    playbackRequested = false
                    return Decision.IGNORED
                }
                Decision.RESUME
            }
        }
    }
}
