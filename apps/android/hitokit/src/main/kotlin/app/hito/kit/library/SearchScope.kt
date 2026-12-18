package app.hito.kit.library

import java.text.Normalizer
import java.util.Locale

enum class SearchScope(val rawValue: String) {
    ALL("all"),
    TRACKS("tracks"),
    ALBUMS("albums"),
    ARTISTS("artists");

    enum class Top {
        ARTIST,
        TRACK,
        ALBUM
    }

    val id: String
        get() = rawValue

    val label: String
        get() = when (this) {
            ALL -> "All"
            TRACKS -> "Tracks"
            ALBUMS -> "Albums"
            ARTISTS -> "Artists"
        }

    companion object {
        const val TRACK_PREVIEW: Int = 8
        private val DIACRITICS_REGEX: Regex = Regex("\\p{InCombiningDiacriticalMarks}+")

        internal fun fold(text: String): String {
            val trimmed = text.trim { it.isWhitespace() }
            val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
            return DIACRITICS_REGEX.replace(normalized, "").lowercase(Locale.getDefault())
        }

        fun topKind(query: String, tracks: Int, albums: Int, artistNames: List<String>): Top? {
            val wanted = fold(query)
            if (artistNames.any { fold(it) == wanted }) return Top.ARTIST
            if (tracks > 0) return Top.TRACK
            if (albums > 0) return Top.ALBUM
            return if (artistNames.isEmpty()) null else Top.ARTIST
        }
    }
}
