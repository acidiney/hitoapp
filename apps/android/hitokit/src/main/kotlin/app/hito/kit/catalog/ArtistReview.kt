package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.JSONValue
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class MetadataProvider(
    val id: String,
    val name: String,
    internal val kind: String,
    internal val installation: String?
)

data class ArtistCandidate(
    val id: String,
    val name: String,
    val detail: String?
)

data class ArtistProfile(
    val name: String,
    val detail: String?
)

class ArtistReview(private val api: HitoAPI) {
    data class Session(
        internal val recording: String,
        internal val context: JSONValue
    )

    data class Problem(
        override val message: String
    ) : Exception(message)

    @Serializable
    internal data class Settings(
        val enabled: Boolean,
        val providers: List<Provider>
    ) {
        @Serializable
        data class Provider(
            val kind: String,
            @SerialName("installation_id") val installationId: String? = null
        )
    }

    @Serializable
    internal data class ProviderBody(
        val kind: String,
        @SerialName("installation_id") val installationId: String? = null
    )

    @Serializable
    internal data class Start(
        val provider: ProviderBody
    )

    @Serializable
    internal data class Search(
        val context: JSONValue,
        val search: Query
    ) {
        @OptIn(ExperimentalSerializationApi::class)
        @Serializable
        data class Query(
            val query: String,
            @EncodeDefault val limit: Int = 20,
            @EncodeDefault val cursor: String? = null,
            @EncodeDefault val snapshot: String? = null
        )
    }

    @Serializable
    internal data class Pick(
        val context: JSONValue,
        @SerialName("provider_artist_id") val providerArtistId: String
    )

    @Serializable
    internal data class Named(
        val id: String,
        val name: String
    )

    @Serializable
    internal data class Candidate(
        val artist: Named,
        val kind: String? = null,
        val disambiguation: String? = null,
        val country: String? = null,
        @SerialName("begin_year") val beginYear: Int? = null
    )

    @Serializable
    internal data class Found(
        val status: String,
        val context: JSONValue? = null,
        val page: PageWire? = null
    ) {
        @Serializable
        data class PageWire(
            val items: List<Candidate>
        )
    }

    @Serializable
    internal data class Profile(
        val artist: Named,
        val kind: String? = null,
        val disambiguation: String? = null
    )

    @Serializable
    internal data class Previewed(
        val status: String,
        val context: JSONValue? = null,
        val profile: Profile? = null
    )

    @Serializable
    internal data class Confirmed(
        val id: String
    )

    suspend fun providers(named: Map<String, String>): List<MetadataProvider> {
        val settings = api.get<Settings>(listOf("api", "v1", "metadata", "settings"))
        if (!settings.enabled) return emptyList()
        return settings.providers.mapNotNull { provider ->
            when (provider.kind) {
                "builtin_musicbrainz" -> MetadataProvider(
                    id = provider.kind,
                    name = "MusicBrainz",
                    kind = provider.kind,
                    installation = null
                )
                "http_plugin" -> provider.installationId?.let { id ->
                    MetadataProvider(
                        id = id,
                        name = named[id] ?: "Plugin",
                        kind = provider.kind,
                        installation = id
                    )
                }
                else -> null
            }
        }
    }

    suspend fun start(recording: String, provider: MetadataProvider): Session {
        val context = guarded {
            api.post<Start, JSONValue>(
                path(recording, "context"),
                Start(provider = ProviderBody(kind = provider.kind, installationId = provider.installation))
            )
        }
        return Session(recording = recording, context = context)
    }

    suspend fun search(query: String, inSession: Session): Pair<Session, List<ArtistCandidate>> {
        val found = guarded {
            api.post<Search, Found>(
                path(inSession.recording, "search"),
                Search(
                    context = inSession.context,
                    search = Search.Query(query = query.trim { it.isWhitespace() })
                )
            )
        }
        val page = found.page
        if (found.status != "available" || page == null) {
            throw problem(found.status)
        }
        val candidates = page.items.map { item ->
            ArtistCandidate(
                id = item.artist.id,
                name = item.artist.name,
                detail = facts(
                    listOf(
                        kind(item.kind),
                        item.disambiguation,
                        item.country,
                        item.beginYear?.toString()
                    )
                )
            )
        }
        return Session(recording = inSession.recording, context = found.context ?: inSession.context) to candidates
    }

    suspend fun preview(candidate: ArtistCandidate, inSession: Session): Pair<Session, ArtistProfile> {
        val previewed = guarded {
            api.post<Pick, Previewed>(
                path(inSession.recording, "preview"),
                Pick(context = inSession.context, providerArtistId = candidate.id)
            )
        }
        val profile = previewed.profile
        if (previewed.status != "available" || profile == null) {
            throw problem(previewed.status)
        }
        return Session(
            recording = inSession.recording,
            context = previewed.context ?: inSession.context
        ) to ArtistProfile(
            name = profile.artist.name,
            detail = facts(listOf(kind(profile.kind), profile.disambiguation))
        )
    }

    suspend fun confirm(candidate: ArtistCandidate, inSession: Session) {
        guarded {
            api.post<Pick, Confirmed>(
                path(inSession.recording, "confirm"),
                Pick(context = inSession.context, providerArtistId = candidate.id)
            )
        }
    }

    private fun path(recording: String, step: String): List<String> =
        listOf("api", "v1", "recordings", recording, "artist-review", step)

    private suspend fun <Value> guarded(call: suspend () -> Value): Value =
        try {
            call()
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) {
                throw Problem("This track changed while you were choosing. Start again.")
            }
            throw error
        }

    companion object {
        internal fun problem(status: String): Problem = when (status) {
            "disabled" -> Problem("Track details from plugins are off in your settings.")
            "unsupported" -> Problem("This provider can't search for artists.")
            "cancelled" -> Problem("The search was cancelled. Try again.")
            else -> Problem("The provider didn't answer. Try again.")
        }

        internal fun kind(kind: String?): String? {
            if (kind.isNullOrEmpty()) return null
            return kind.replaceFirstChar { it.uppercase() }
        }

        internal fun facts(parts: List<String?>): String? {
            val present = parts.filterNotNull().filter { it.isNotEmpty() }
            return if (present.isEmpty()) null else present.joinToString(" · ")
        }
    }
}
