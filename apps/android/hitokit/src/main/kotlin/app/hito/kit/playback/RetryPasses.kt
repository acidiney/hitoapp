package app.hito.kit.playback

class RetryPasses {
    data class Pass(
        val attempt: Int,
        val of: Int,
        val wait: Double
    )

    var attempt: Int = 1
        private set

    fun next(): Pass? {
        if (attempt >= COUNT) return null
        attempt += 1
        return Pass(attempt = attempt, of = COUNT, wait = waits[attempt - 2])
    }

    companion object {
        const val COUNT: Int = 3
        private val waits: List<Double> = listOf(0.5, 1.0)
    }
}
