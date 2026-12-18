package app.hito.kit.playback

object SourceFallback {
    const val ATTEMPTS: Int = 6

    fun allows(tried: Int, enabled: Boolean): Boolean =
        tried == 0 || (enabled && tried < ATTEMPTS)
}
