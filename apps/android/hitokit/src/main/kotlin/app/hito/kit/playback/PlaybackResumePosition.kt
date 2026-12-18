package app.hito.kit.playback

class PlaybackResumePosition {
    private var recordingId: String? = null
    private var seconds: Double? = null

    fun position(forRecordingId: String): Double? {
        if (recordingId != forRecordingId) return null
        return seconds
    }

    fun set(seconds: Double?, forRecordingId: String?) {
        if (seconds == null || !seconds.isFinite() || seconds < 0.0 || forRecordingId == null) {
            clear()
            return
        }
        this.recordingId = forRecordingId
        this.seconds = seconds
    }

    fun clear() {
        recordingId = null
        seconds = null
    }
}
