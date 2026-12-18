package app.hito.kit.plugins

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Track
import java.time.Instant
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class PluginConnection(
    val id: String,
    val name: String,
    val capabilities: List<String>,
    val health: Health,
    val revision: Int,
    val checkedAt: Instant?,
    var healthReason: String? = null,
    var signsIn: Boolean = false,
    var signedIn: Boolean = false
) {
    @Serializable
    enum class Health {
        @SerialName("ok")
        OK,
        @SerialName("degraded")
        DEGRADED,
        @SerialName("unreachable")
        UNREACHABLE,
        @SerialName("credentials_required")
        CREDENTIALS_REQUIRED
    }

    data class Notice(
        val title: String,
        val hint: String
    )

    val summary: String
        get() = PluginState.named(capabilities).joinToString(" · ")

    val needsSignIn: Boolean
        get() = signsIn && !signedIn

    val notice: Notice?
        get() = when (health) {
            Health.OK -> null
            Health.UNREACHABLE -> Notice(
                title = "$name is not responding right now.",
                hint = "Try again in a moment."
            )
            Health.CREDENTIALS_REQUIRED -> Notice(
                title = "$name needs its credentials updated.",
                hint = "Open the plugin and sign in again."
            )
            Health.DEGRADED -> when (healthReason) {
                "network" -> Notice(
                    title = "Hito cannot reach $name.",
                    hint = "Check the server's internet connection or DNS."
                )
                "refused" -> Notice(
                    title = "$name is refusing requests right now.",
                    hint = "Try again later."
                )
                else -> Notice(
                    title = "$name is having problems right now.",
                    hint = "Try again later."
                )
            }
        }
}

@Serializable
data class PluginResult(
    val id: String,
    val title: String,
    val artist: String,
    @SerialName("duration_ms")
    val durationMs: Int? = null
)

enum class PluginAccount {
    NOT_CONNECTED,
    CONNECTED,
    NEEDS_SIGN_IN_AGAIN
}

data class PluginPower(
    val name: String,
    val providers: List<String>
) {
    val id: String get() = name
}

data class PluginOffer(
    val id: String,
    val name: String,
    val revision: Int
)

data class PluginPreview(
    val digest: String,
    val name: String,
    val turnsOn: List<String>,
    val signsIn: Boolean
)

data class PluginState(
    val connections: List<PluginConnection>,
    val available: List<PluginOffer>
) {
    val powers: List<PluginPower>
        get() = rows.map { (capability, label) ->
            PluginPower(
                name = label,
                providers = connections.filter { capability in it.capabilities }.map { it.name }
            )
        }

    companion object {
        private val rows: List<Pair<String, String>> = listOf(
            "search" to "Search",
            "sources" to "Playback",
            "metadata" to "Track details",
            "playlists" to "Playlists",
            "artwork" to "Covers",
            "lyrics" to "Lyrics"
        )

        private val names: List<Pair<String, String>> = listOf(
            "search" to "Search",
            "sources" to "Playback",
            "source_links" to "Links",
            "playlists" to "Playlists",
            "catalog" to "Browse",
            "metadata" to "Track details",
            "lyrics" to "Lyrics",
            "artwork" to "Covers",
            "source_preparation" to "Faster playback",
            "backing_tracks" to "Backing tracks",
            "featured" to "Featured",
            "dashboard" to "Dashboard"
        )

        internal fun named(capabilities: List<String>): List<String> {
            val known = names.filter { it.first in capabilities }.map { it.second }
            val knownKeys = names.map { it.first }.toSet()
            val unknown = capabilities.filter { it !in knownKeys }.map { raw ->
                val words = raw.replace("_", " ")
                words.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            return known + unknown
        }
    }
}

class Plugins(
    private val api: HitoAPI
) {
    sealed class CheckResult {
        data class Updated(val connection: PluginConnection) : CheckResult()
        data class Review(val digest: String, val wants: List<String>) : CheckResult()
    }

    @Serializable
    private data class Authorization(val kind: String)

    @Serializable
    private data class Manifest(
        val name: String,
        val capabilities: List<String>,
        val authorization: Authorization? = null
    )

    @Serializable
    private data class Health(
        val state: PluginConnection.Health,
        val reason: String? = null
    )

    @Serializable
    private data class Installation(
        val id: String,
        @SerialName("service_id")
        val serviceId: String,
        val manifest: Manifest,
        val health: Health? = null,
        val revision: Int,
        @SerialName("checked_at")
        val checkedAt: Long? = null,
        @SerialName("credential_set")
        val credentialSet: Boolean? = null
    ) {
        val connection: PluginConnection
            get() = PluginConnection(
                id = id,
                name = manifest.name,
                capabilities = manifest.capabilities,
                health = health?.state ?: PluginConnection.Health.OK,
                revision = revision,
                checkedAt = checkedAt?.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it) },
                healthReason = health?.reason,
                signsIn = manifest.authorization != null,
                signedIn = credentialSet ?: false
            )
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class Refresh(
        val revision: Int,
        @SerialName("accept_manifest_digest")
        val acceptManifestDigest: String?,
        @EncodeDefault
        val credential: Keep = Keep()
    ) {
        @OptIn(ExperimentalSerializationApi::class)
        @Serializable
        data class Keep(
            @EncodeDefault
            val action: String = "keep"
        )
    }

    @Serializable
    private data class Refreshed(
        val kind: String,
        val digest: String? = null,
        val manifest: Manifest? = null,
        val installation: Installation? = null
    )

    @Serializable
    private data class Service(
        val id: String,
        val name: String,
        val revision: Int
    )

    @Serializable
    private data class Settings(
        val installations: List<Installation>,
        val services: List<Service>
    )

    @Serializable
    private data class Revision(val revision: Int)

    @Serializable
    private data class Search(
        @SerialName("installation_revision")
        val installationRevision: Int,
        val query: String,
        val limit: Int
    )

    @Serializable
    private data class Found(val items: List<PluginResult>)

    @Serializable
    private data class Adopt(
        @SerialName("installation_revision")
        val installationRevision: Int,
        @SerialName("provider_recording_id")
        val providerRecordingId: String
    )

    @Serializable
    private data class AccountStatus(val status: String)

    @Serializable
    private data class Install(
        @SerialName("service_id")
        val serviceId: String,
        @SerialName("service_revision")
        val serviceRevision: Int,
        @SerialName("bearer_token")
        val bearerToken: String?,
        @SerialName("accept_manifest_digest")
        val acceptManifestDigest: String? = null
    )

    @Serializable
    private data class Previewed(
        val digest: String,
        val manifest: Manifest
    )

    suspend fun load(): PluginState {
        val settings = api.get<Settings>(listOf("api", "v1", "plugins"))
        val connected = settings.installations.map { it.serviceId }.toSet()
        return PluginState(
            connections = settings.installations.map { it.connection },
            available = settings.services
                .filter { it.id !in connected }
                .map { PluginOffer(id = it.id, name = it.name, revision = it.revision) }
        )
    }

    suspend fun check(
        id: String,
        revision: Int,
        had: List<String> = emptyList(),
        signsIn: Boolean = false,
        accept: String? = null
    ): CheckResult {
        val result = api.post<Refresh, Refreshed>(
            listOf("api", "v1", "plugins", id, "refresh"),
            Refresh(revision = revision, acceptManifestDigest = accept)
        )
        if (result.kind != "review_required" || result.digest == null || result.manifest == null) {
            val installation = result.installation ?: throw HitoAPI.Problem.Unexpected(200)
            return CheckResult.Updated(installation.connection)
        }
        val extra = if (result.manifest.authorization != null && !signsIn) {
            listOf("Account sign-in")
        } else {
            emptyList()
        }
        val wants = PluginState.named(result.manifest.capabilities.filter { it !in had }) + extra
        return CheckResult.Review(digest = result.digest, wants = wants)
    }

    suspend fun remove(id: String, revision: Int) {
        api.delete<Revision, Unit>(listOf("api", "v1", "plugins", id), Revision(revision))
    }

    suspend fun search(id: String, revision: Int, query: String): List<PluginResult> =
        api.post<Search, Found>(
            listOf("api", "v1", "plugins", id, "search"),
            Search(installationRevision = revision, query = query, limit = 10)
        ).items

    suspend fun adopt(id: String, revision: Int, result: String): Track =
        api.post(
            listOf("api", "v1", "plugins", id, "recordings"),
            Adopt(installationRevision = revision, providerRecordingId = result)
        )

    suspend fun account(id: String): PluginAccount =
        when (api.get<AccountStatus>(listOf("api", "v1", "plugins", id, "connection")).status) {
            "connected" -> PluginAccount.CONNECTED
            "needs_reauthorization" -> PluginAccount.NEEDS_SIGN_IN_AGAIN
            else -> PluginAccount.NOT_CONNECTED
        }

    suspend fun signOut(id: String) {
        api.delete<Unit>(listOf("api", "v1", "plugins", id, "connection"))
    }

    suspend fun preview(offer: PluginOffer, token: String): PluginPreview {
        val previewed = api.post<Install, Previewed>(
            listOf("api", "v1", "plugins", "preview"),
            Install(
                serviceId = offer.id,
                serviceRevision = offer.revision,
                bearerToken = key(token)
            )
        )
        return PluginPreview(
            digest = previewed.digest,
            name = previewed.manifest.name,
            turnsOn = PluginState.named(previewed.manifest.capabilities),
            signsIn = previewed.manifest.authorization != null
        )
    }

    suspend fun connect(offer: PluginOffer, token: String, digest: String): PluginConnection =
        api.post<Install, Installation>(
            listOf("api", "v1", "plugins"),
            Install(
                serviceId = offer.id,
                serviceRevision = offer.revision,
                bearerToken = key(token),
                acceptManifestDigest = digest
            )
        ).connection

    companion object {
        private fun key(token: String): String? {
            val trimmed = token.trim()
            return trimmed.ifEmpty { null }
        }
    }
}
