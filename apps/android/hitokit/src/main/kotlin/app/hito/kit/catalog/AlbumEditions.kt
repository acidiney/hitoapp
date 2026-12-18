package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Track
import app.hito.kit.plugins.Plugins
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class SavedEdition(
    @SerialName("recording_id") val recordingId: String,
    @SerialName("association_id") val associationId: String,
    @SerialName("release_group_id") val releaseGroupId: String,
    @SerialName("edition_id") val editionId: String
)

@Serializable
data class CatalogAnchor(
    @SerialName("recording_id") val recordingId: String,
    @SerialName("association_id") val associationId: String
)

data class EditionOption(
    val id: String,
    val releaseGroupId: String,
    val name: String,
    val detail: String?
) {
    data class Unavailable(val reason: String) : Exception(reason)

    class Changed : Exception() {
        override fun equals(other: Any?): Boolean = other is Changed

        override fun hashCode(): Int = javaClass.hashCode()
    }

    val label: String
        get() = listOfNotNull(name, detail).joinToString(" · ")

    internal fun saved(anchor: CatalogAnchor): SavedEdition = SavedEdition(
        recordingId = anchor.recordingId,
        associationId = anchor.associationId,
        releaseGroupId = releaseGroupId,
        editionId = id
    )
}

data class EditionTrack(
    val id: String,
    val number: String?,
    val title: String,
    val durationMs: Int?,
    val providerRecording: String?,
    val owned: Track?,
    val attached: Boolean
) {
    val note: String?
        get() {
            if (owned != null) return null
            if (attached) return "Already attached to another recording"
            return if (providerRecording == null) {
                "Not in your library · No provider identity for this track"
            } else {
                "Not in your library"
            }
        }
}

data class CompleteAlbum(
    val editionName: String,
    val editionId: String,
    val associationId: String,
    val releaseGroupId: String,
    val tracks: List<EditionTrack>,
    val adoption: Adoption?
) {
    data class Adoption(
        val installation: String,
        val revision: Int
    )

    val ownedCount: Int
        get() = tracks.count { it.owned != null }

    val summary: String
        get() = "$ownedCount of ${tracks.size} in your library"

    val addable: List<EditionTrack>
        get() = tracks.filter { it.owned == null && !it.attached }

    fun replacing(id: String, with: Track): CompleteAlbum = copy(
        tracks = tracks.map { track ->
            if (track.id == id) {
                track.copy(owned = with, attached = false)
            } else {
                track
            }
        }
    )
}

sealed interface EditionRead {
    data class Available(val album: CompleteAlbum) : EditionRead
    data class Unavailable(val reason: String) : EditionRead
}

sealed interface TrackAudio {
    data class Saved(val track: Track) : TrackAudio
    data class Missing(val reason: String) : TrackAudio
}

class AlbumEditions(private val api: HitoAPI) {
    @Serializable
    internal data class Occurrence(
        val id: String,
        val number: String? = null,
        val kind: String,
        val title: String,
        @SerialName("duration_ms") val durationMs: Int? = null,
        @SerialName("recording_id") val recordingId: String? = null
    ) {
        @Serializable
        data class Locator(
            @SerialName("release_group_id") val releaseGroupId: String,
            @SerialName("edition_id") val editionId: String,
            @SerialName("occurrence_id") val occurrenceId: String? = null
        )
    }

    @Serializable
    internal data class Medium(val tracks: List<Occurrence>)

    @Serializable
    internal data class Edition(
        val id: String,
        @SerialName("release_group_id") val releaseGroupId: String,
        val title: String,
        val media: List<Medium>
    )

    @Serializable
    internal data class Match(
        @SerialName("occurrence_id") val occurrenceId: String,
        val recording: Track
    )

    @Serializable
    internal data class Adoption(
        @SerialName("installation_id") val installationId: String,
        @SerialName("installation_revision") val installationRevision: Int
    )

    @Serializable
    internal data class Listing(
        val status: String,
        @SerialName("association_id") val associationId: String? = null,
        val edition: Edition? = null,
        val matches: List<Match>? = null,
        val linked: List<Match>? = null,
        @SerialName("attached_occurrences") val attachedOccurrences: List<String>? = null,
        val adoption: Adoption? = null
    )

    @Serializable
    internal data class Found(
        val status: String,
        val recording: Track? = null
    )

    @Serializable
    internal data class Find(
        @SerialName("recording_id") val recordingId: String,
        @SerialName("association_id") val associationId: String,
        @SerialName("release_group_id") val releaseGroupId: String,
        @SerialName("edition_id") val editionId: String,
        @SerialName("occurrence_id") val occurrenceId: String
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class Continue(
        val continuation: String?,
        @EncodeDefault val limit: Int = 20
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class EditionsOf(
        @SerialName("release_group_id") val releaseGroupId: String,
        val continuation: String?,
        @EncodeDefault val limit: Int = 20
    )

    @Serializable
    internal data class Listed<Item>(
        val status: String,
        val continuation: String? = null,
        val page: PageWire<Item>? = null
    ) {
        @Serializable
        data class PageWire<T>(val items: List<T>)
    }

    @Serializable
    internal data class Group(
        val id: String,
        val title: String,
        val kind: String? = null
    )

    @Serializable
    internal data class Choice(
        val id: String,
        val title: String,
        val disambiguation: String? = null,
        @SerialName("release_date") val releaseDate: String? = null,
        val country: String? = null
    )

    @Serializable
    internal data class Save(
        @SerialName("request_id") val requestId: String,
        @SerialName("expected_revision") val expectedRevision: Int,
        @SerialName("recording_id") val recordingId: String,
        @SerialName("association_id") val associationId: String,
        @SerialName("release_group_id") val releaseGroupId: String,
        @SerialName("edition_id") val editionId: String
    )

    @Serializable
    internal data class Clear(
        @SerialName("request_id") val requestId: String,
        @SerialName("expected_revision") val expectedRevision: Int
    )

    @Serializable
    internal data class Receipt(val revision: Int)

    suspend fun read(release: String): EditionRead =
        read(api.postEmpty<Listing>(listOf("api", "v1", "albums", release, "edition", "track-list")))

    suspend fun options(forTitle: String, anchor: CatalogAnchor): List<EditionOption> {
        val assoc = association(anchor)
        val wanted = normalized(forTitle)
        var continuation: String? = null
        var group: Group? = null
        for (attempt in 0 until PAGES) {
            val listed = api.post<Continue, Listed<Group>>(
                assoc + "discography",
                Continue(continuation = continuation)
            )
            if (listed.status != "available") {
                throw EditionOption.Unavailable(reason = explain(listed.status))
            }
            val matching = (listed.page?.items ?: emptyList()).filter { normalized(it.title) == wanted }
            group = matching.firstOrNull { it.kind == "album" } ?: matching.firstOrNull()
            continuation = listed.continuation
            if (group != null || continuation == null) break
        }
        val matched = group ?: return emptyList()
        return editions(of = matched.id, anchor = anchor)
    }

    suspend fun editions(of: String, anchor: CatalogAnchor): List<EditionOption> {
        val options = mutableListOf<EditionOption>()
        var continuation: String? = null
        for (attempt in 0 until PAGES) {
            val listed = api.post<EditionsOf, Listed<Choice>>(
                association(anchor) + "release-group-editions",
                EditionsOf(releaseGroupId = of, continuation = continuation)
            )
            if (listed.status != "available") {
                throw EditionOption.Unavailable(reason = explain(listed.status))
            }
            options += (listed.page?.items ?: emptyList()).map { choice ->
                val year = choice.releaseDate?.take(4)
                val facts = listOfNotNull(year, choice.country)
                EditionOption(
                    id = choice.id,
                    releaseGroupId = of,
                    name = named(choice.disambiguation) ?: choice.title,
                    detail = if (facts.isEmpty()) null else facts.joinToString(" · ")
                )
            }
            continuation = listed.continuation
            if (continuation == null) break
        }
        return options
    }

    suspend fun catalog(option: EditionOption, anchor: CatalogAnchor): EditionRead =
        read(
            api.post<Occurrence.Locator, Listing>(
                association(anchor) + "edition-track-list",
                Occurrence.Locator(releaseGroupId = option.releaseGroupId, editionId = option.id)
            )
        )

    suspend fun find(track: EditionTrack, of: CompleteAlbum, anchor: CatalogAnchor): TrackAudio {
        val found = api.post<Occurrence.Locator, Found>(
            association(anchor) + "edition-track-audio",
            Occurrence.Locator(releaseGroupId = of.releaseGroupId, editionId = of.editionId, occurrenceId = track.id)
        )
        val recording = found.recording
        if (found.status == "saved" && recording != null) return TrackAudio.Saved(recording)
        return TrackAudio.Missing(explainFind(found.status))
    }

    suspend fun preview(option: EditionOption, release: String, anchor: CatalogAnchor): EditionRead =
        read(
            api.post<SavedEdition, Listing>(
                listOf("api", "v1", "albums", release, "edition-track-list"),
                option.saved(anchor)
            )
        )

    suspend fun choose(
        option: EditionOption,
        release: String,
        anchor: CatalogAnchor,
        revision: Int,
        request: UUID
    ): Int {
        val saved = option.saved(anchor)
        return try {
            api.put<Save, Receipt>(
                listOf("api", "v1", "albums", release, "edition"),
                Save(
                    requestId = request.toString().lowercase(),
                    expectedRevision = revision,
                    recordingId = saved.recordingId,
                    associationId = saved.associationId,
                    releaseGroupId = saved.releaseGroupId,
                    editionId = saved.editionId
                )
            ).revision
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) throw EditionOption.Changed()
            throw error
        }
    }

    suspend fun forget(release: String, revision: Int, request: UUID): Int =
        try {
            api.post<Clear, Receipt>(
                listOf("api", "v1", "albums", release, "edition", "clear"),
                Clear(requestId = request.toString().lowercase(), expectedRevision = revision)
            ).revision
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) throw EditionOption.Changed()
            throw error
        }

    suspend fun add(
        track: EditionTrack,
        of: CompleteAlbum,
        release: String,
        saved: SavedEdition
    ): TrackAudio {
        val adoption = of.adoption
        val provider = track.providerRecording
        if (adoption != null && provider != null) {
            return TrackAudio.Saved(Plugins(api).adopt(adoption.installation, revision = adoption.revision, result = provider))
        }
        val found = api.post<Find, Found>(
            listOf("api", "v1", "albums", release, "edition-track-audio"),
            Find(
                recordingId = saved.recordingId,
                associationId = of.associationId,
                releaseGroupId = of.releaseGroupId,
                editionId = of.editionId,
                occurrenceId = track.id
            )
        )
        val recording = found.recording
        if (found.status == "saved" && recording != null) return TrackAudio.Saved(recording)
        return TrackAudio.Missing(explainFind(found.status))
    }

    companion object {
        internal const val PAGES: Int = 10

        internal fun read(listing: Listing): EditionRead {
            val edition = listing.edition
            val associationId = listing.associationId
            if (listing.status != "available" || edition == null || associationId == null) {
                return EditionRead.Unavailable(explain(listing.status))
            }
            val owned = mutableMapOf<String, Track>()
            for (match in listing.matches ?: listing.linked ?: emptyList()) {
                if (match.occurrenceId !in owned) {
                    owned[match.occurrenceId] = match.recording
                }
            }
            val attached = (listing.attachedOccurrences ?: emptyList()).toSet()
            val tracks = edition.media
                .flatMap { it.tracks }
                .filter { it.kind == "audio" }
                .map { occ ->
                    val ownedTrack = owned[occ.id]
                    EditionTrack(
                        id = occ.id,
                        number = occ.number,
                        title = occ.title,
                        durationMs = occ.durationMs,
                        providerRecording = occ.recordingId,
                        owned = ownedTrack,
                        attached = occ.id in attached && ownedTrack == null
                    )
                }
            return EditionRead.Available(
                CompleteAlbum(
                    editionName = edition.title,
                    editionId = edition.id,
                    associationId = associationId,
                    releaseGroupId = edition.releaseGroupId,
                    tracks = tracks,
                    adoption = listing.adoption?.let {
                        CompleteAlbum.Adoption(installation = it.installationId, revision = it.installationRevision)
                    }
                )
            )
        }

        internal fun association(anchor: CatalogAnchor): List<String> =
            listOf("api", "v1", "recordings", anchor.recordingId, "artist-associations", anchor.associationId)

        internal fun normalized(title: String): String =
            title.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

        internal fun named(disambiguation: String?): String? {
            if (disambiguation.isNullOrEmpty()) return null
            return disambiguation.replaceFirstChar { it.uppercase() }
        }

        internal fun explain(status: String): String = when (status) {
            "disabled" -> "Track details from plugins are off in your settings."
            "unsupported" -> "The plugin can't list this edition's tracks."
            "needs_choice" -> "The saved edition can't be used any more. Choose the edition again."
            "cancelled" -> "Reading the edition was cancelled. Try again."
            else -> "This edition's track list isn't available. Try again."
        }

        internal fun explainFind(status: String): String = when (status) {
            "no_match", "insufficient_evidence" -> "No audio found"
            "no_providers" -> "No connected plugin can find audio"
            "search_off" -> "Plugin search is off in your settings"
            "busy" -> "Hito is busy. Try again."
            "changed" -> "The album changed. Reload it."
            "disabled" -> "Track details from plugins are off in your settings"
            else -> "Couldn't find audio"
        }
    }
}
