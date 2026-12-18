package app.hito.kit.library

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class Genres(private val api: HitoAPI) {
    data class TracksPage(
        val items: List<Track>,
        val next: String?
    )

    @Serializable
    internal data class WireTracks(
        val items: List<Track>,
        @SerialName("next_after") val nextAfter: String? = null
    )

    suspend fun list(): List<Genre> =
        api.get(listOf("api", "v1", "genres"))

    suspend fun tracks(key: String, after: String?): TracksPage {
        val query = mutableListOf(QueryParam("key", key), QueryParam("limit", "100"))
        if (after != null) query.add(QueryParam("after", after))
        val page = api.get<WireTracks>(listOf("api", "v1", "genres", "tracks"), query)
        return TracksPage(items = page.items, next = page.nextAfter)
    }

    suspend fun tracks(key: String, after: String?, past: Int): TracksPage {
        val items = mutableListOf<Track>()
        val known = mutableSetOf<String>()
        var next = after
        do {
            val page = tracks(key, after = next)
            for (track in page.items) {
                if (known.add(track.id)) {
                    items.add(track)
                }
            }
            next = page.next
        } while (items.size <= past && next != null)
        return TracksPage(items = items, next = next)
    }

    suspend fun detail(key: String): GenreDetail =
        api.get(listOf("api", "v1", "genres", "detail"), listOf(QueryParam("key", key)))
}

@Serializable
data class Genre(
    val key: String,
    val label: String,
    @SerialName("track_count") val trackCount: Int
) {
    val id: String
        get() = key

    val title: String
        get() {
            if (label.any { it.isUpperCase() }) return label
            val words = mutableListOf<String>()
            val current = StringBuilder()
            for (character in label) {
                if (character == ' ' || character == '-') {
                    words.add(titled(current.toString()))
                    words.add(character.toString())
                    current.clear()
                } else {
                    current.append(character)
                }
            }
            words.add(titled(current.toString()))
            return words.joinToString("")
        }

    val shortCount: String
        get() = if (trackCount >= COUNT_CAP) {
            "${java.text.NumberFormat.getNumberInstance(java.util.Locale.US).format(COUNT_CAP)}+"
        } else {
            trackCount.toString()
        }

    val count: String
        get() = "$shortCount ${if (trackCount == 1) "track" else "tracks"}"

    companion object {
        internal val ACRONYMS: Set<String> = setOf("r&b", "edm", "uk", "us", "dj", "mpb")
        internal const val COUNT_CAP: Int = 1000

        internal fun titled(word: String): String {
            if (word in ACRONYMS) return word.uppercase(java.util.Locale.US)
            return word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.US) else it.toString() }
        }
    }
}

@Serializable
data class GenreDetail(
    val genre: Genre,
    val albums: List<Album>,
    val tracks: List<Track>
) {
    val mayHaveMore: Boolean
        get() = tracks.size >= PREVIEW_LIMIT

    companion object {
        const val PREVIEW_LIMIT: Int = 100
    }
}
