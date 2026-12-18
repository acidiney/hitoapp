package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import kotlin.math.floor
import kotlin.math.max
import okhttp3.HttpUrl

enum class StreamingQuality(val rawValue: String) {
    ORIGINAL("original"),
    HIGH("high"),
    SAVER("saver");

    val title: String
        get() = when (this) {
            ORIGINAL -> "Original"
            HIGH -> "High"
            SAVER -> "Data saver"
        }

    val choice: String
        get() = when (this) {
            ORIGINAL -> "Original"
            HIGH -> "High · AAC 256 kbit/s"
            SAVER -> "Data saver · AAC 128 kbit/s"
        }

    companion object {
        fun key(account: String): String = "app.hito.streaming-quality.$account"

        fun preferred(store: KeyValueStore, account: String): StreamingQuality =
            store.getString(key(account))?.let { raw ->
                entries.firstOrNull { it.rawValue == raw }
            } ?: ORIGINAL

        fun setPreferred(quality: StreamingQuality, store: KeyValueStore, account: String) {
            store.putString(key(account), quality.rawValue)
        }

        fun clearPreferred(store: KeyValueStore, account: String) {
            store.remove(key(account))
        }
    }
}

data class StreamChoice(
    val url: HttpUrl,
    val quality: StreamingQuality,
    val startOffset: Double,
    val fallback: String?
) {
    companion object {
        const val ORIGINAL_ONLY: String = "This track plays at original quality"
    }
}

suspend fun Playback.stream(
    request: AudioRequest,
    quality: StreamingQuality,
    fromSeconds: Double
): StreamChoice {
    val original = StreamChoice(
        url = request.url,
        quality = StreamingQuality.ORIGINAL,
        startOffset = 0.0,
        fallback = null
    )
    if (quality == StreamingQuality.ORIGINAL) return original
    val startMs = max(0, floor(fromSeconds * 1000.0).toInt())
    val query = listOf(
        QueryParam(name = "quality", value = quality.rawValue),
        QueryParam(name = "start_ms", value = startMs.toString())
    )
    val path = listOf("api", "v1", "playback", "leases", request.leaseId, "audio")
    val response = api.head(path, query = query)
    val fallback = StreamChoice(
        url = request.url,
        quality = StreamingQuality.ORIGINAL,
        startOffset = 0.0,
        fallback = StreamChoice.ORIGINAL_ONLY
    )
    when (response.statusCode) {
        200 -> Unit
        429 -> throw HitoAPI.Problem.Refused(429)
        503, 504 -> throw HitoAPI.Problem.Unexpected(response.statusCode)
        403, 404 -> throw HitoAPI.Problem.Refused(response.statusCode)
        else -> return fallback
    }
    if (response.headers["X-Hito-Stream-Quality"] != quality.rawValue) return fallback
    val confirmed = response.headers["X-Hito-Stream-Start-Ms"]?.toIntOrNull() ?: return fallback
    if (confirmed != startMs) return fallback
    val url = api.request(path, query = query).url
    return StreamChoice(
        url = url,
        quality = quality,
        startOffset = confirmed.toDouble() / 1000.0,
        fallback = null
    )
}
