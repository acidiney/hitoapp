package app.hito.kit.admin

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.Page
import app.hito.kit.api.QueryParam
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ReviewCandidate(
    @SerialName("provider_artist_id")
    val providerArtistId: String,
    val name: String,
    val disambiguation: String? = null,
    val kind: String? = null,
    val country: String? = null,
    @SerialName("corroborated_titles")
    val corroboratedTitles: Int,
    @SerialName("in_library")
    val inLibrary: Boolean,
    val origin: String
) {
    val id: String
        get() = providerArtistId

    val label: String
        get() = listOfNotNull(name, disambiguation).joinToString(", ")

    val details: String
        get() {
            val countryName = country?.let { code ->
                val display = Locale("", code).getDisplayCountry(Locale.ENGLISH)
                display.takeIf { it.isNotEmpty() && it != code } ?: display.ifEmpty { null }
            }
            val parts = mutableListOf<String>()
            disambiguation?.let(parts::add)
            kind?.let(parts::add)
            countryName?.let(parts::add)
            if (origin == "matched_on_other_tracks") {
                parts.add("Matched on ${ReviewItem.count(corroboratedTitles, "other track", "other tracks")} of this credit")
            } else if (corroboratedTitles > 0) {
                parts.add("${ReviewItem.count(corroboratedTitles, "title", "titles")} match your library")
            }
            if (inLibrary) {
                parts.add("already in your artists")
            }
            if (origin == "chosen_artist") {
                parts.add(0, "Same artist as $name")
                parts.add(1, "you already chose this artist for another credit")
            }
            return parts.joinToString(" · ")
        }
}

@Serializable
data class ReviewItem(
    @SerialName("artist_id")
    val artistId: String,
    val name: String,
    @SerialName("undecided_tracks")
    val undecidedTracks: Int,
    @SerialName("needs_search")
    val needsSearch: Boolean,
    @SerialName("search_recording_id")
    val searchRecordingId: String? = null,
    val candidates: List<ReviewCandidate>
) {
    val id: String
        get() = artistId

    val tracks: String
        get() = count(undecidedTracks, "track", "tracks")

    companion object {
        internal fun count(value: Int, one: String, many: String): String =
            "$value ${if (value == 1) one else many}"
    }
}

class ReviewQueue(
    private val api: HitoAPI
) {
    @Serializable
    private data class Confirm(
        @SerialName("request_id")
        val requestId: String,
        @SerialName("provider_artist_id")
        val providerArtistId: String,
        val after: String?
    )

    @Serializable
    private data class Confirmation(
        @SerialName("next_after")
        val nextAfter: String? = null
    )

    @Serializable
    private data class Choice(
        @SerialName("provider_artist_id")
        val providerArtistId: String? = null
    )

    suspend fun waiting(offset: Int): Page<ReviewItem> =
        api.get(basePath, query = window(offset))

    suspend fun dismissed(offset: Int): Page<ReviewItem> =
        api.get(basePath + "dismissed", query = window(offset))

    suspend fun confirm(credit: String, artist: String) {
        var after: String? = null
        repeat(CONFIRM_STEPS) {
            val receipt = api.post<Confirm, Confirmation>(
                basePath + listOf(credit, "confirm"),
                Confirm(
                    requestId = UUID.randomUUID().toString().lowercase(),
                    providerArtistId = artist,
                    after = after
                )
            )
            val next = receipt.nextAfter ?: return
            after = next
        }
    }

    suspend fun dismiss(credit: String, artist: String?) {
        api.post<Choice, Unit>(basePath + listOf(credit, "dismiss"), Choice(providerArtistId = artist))
    }

    suspend fun restore(credit: String, artist: String?) {
        api.post<Choice, Unit>(basePath + listOf(credit, "restore"), Choice(providerArtistId = artist))
    }

    companion object {
        private const val PAGE_SIZE: Int = 50
        private const val CONFIRM_STEPS: Int = 10
        private val basePath = listOf("api", "v1", "artist-matching", "review-queue")

        private fun window(offset: Int): List<QueryParam> = listOf(
            QueryParam("limit", PAGE_SIZE.toString()),
            QueryParam("offset", offset.toString())
        )
    }
}
