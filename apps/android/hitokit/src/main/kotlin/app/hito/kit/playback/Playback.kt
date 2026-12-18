package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.HttpUrl

data class AudioRequest(
    val leaseId: String,
    val recordingId: String,
    val sourceId: String,
    val sourceLabel: String,
    val url: HttpUrl,
    val headers: Map<String, String>
) {
    fun sessionCookie(assetUrl: HttpUrl, api: HitoAPI): Cookie? {
        if (!AccountPlaybackStorage.isValidUuid(leaseId)) return null
        if (!api.address.isSameServer(assetUrl) || !api.address.isSameServer(url)) return null
        if (assetUrl.username.isNotEmpty() || assetUrl.password.isNotEmpty() || assetUrl.fragment != null) return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return null
        val expectedPath = api.address.url(listOf("api", "v1", "playback", "leases", leaseId, "audio")).encodedPath
        if (url.encodedPath != expectedPath || assetUrl.encodedPath != expectedPath) return null
        if (headers != api.authorization) return null
        val token = api.token
        if (token.isEmpty()) return null
        return Cookie.Builder()
            .name("hito_session")
            .value(token)
            .domain(assetUrl.host)
            .path(assetUrl.encodedPath)
            .httpOnly()
            .apply { if (assetUrl.isHttps) secure() }
            .build()
    }
}

data class PlaybackSource(
    val id: String,
    val label: String,
    val provider: String,
    val ready: Boolean,
    val bestGuess: Boolean
) {
    val missingFile: Boolean
        get() = provider == "local" && !ready
}

class Playback(
    internal val api: HitoAPI,
    private val client: String? = null
) {
    sealed class Problem : Exception() {
        data object NoReadySource : Problem()
        data class NotFound(val reason: String, val retryable: Boolean) : Problem()
    }

    sealed interface Finding {
        data object Found : Finding
        data class NotFound(val reason: String) : Finding
    }

    @Serializable
    private data class Resolve(
        @SerialName("request_id") val requestId: String
    )

    @Serializable
    private data class Resolution(
        val outcome: String
    )

    @Serializable
    private data class SourceWire(
        val id: String,
        val label: String,
        val provider: String? = null,
        @SerialName("provider_label") val providerLabel: String? = null,
        val ready: Boolean,
        @SerialName("match_kind") val matchKind: String? = null
    )

    @Serializable
    private data class LeaseWire(
        val id: String
    )

    private data class LookupResult(
        val finding: Finding,
        val retryable: Boolean
    )

    suspend fun find(recording: String, request: UUID): Finding =
        lookup(recording = recording, request = request).finding

    private suspend fun lookup(recording: String, request: UUID): LookupResult {
        val resolution = try {
            api.post<Resolve, Resolution>(
                listOf("api", "v1", "recordings", recording, "sources", "resolve"),
                Resolve(requestId = request.toString())
            )
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) {
                return LookupResult(
                    finding = Finding.NotFound("No service knows this track"),
                    retryable = false
                )
            }
            throw error
        }
        return when (resolution.outcome) {
            "ready" -> LookupResult(finding = Finding.Found, retryable = false)
            "provider_unavailable" -> LookupResult(
                finding = Finding.NotFound("The music service didn't answer"),
                retryable = true
            )
            "protected_choice" -> LookupResult(
                finding = Finding.NotFound("You chose a source for this track. Change it in Source."),
                retryable = false
            )
            "cancelled" -> LookupResult(
                finding = Finding.NotFound("The search was cancelled"),
                retryable = false
            )
            else -> LookupResult(
                finding = Finding.NotFound("No source found"),
                retryable = true
            )
        }
    }

    suspend fun find(recordings: List<String>, each: (String, Finding) -> Unit): Int {
        var found = 0
        for (recording in recordings) {
            coroutineContext.ensureActive()
            val finding = find(recording = recording, request = UUID.randomUUID())
            if (finding == Finding.Found) {
                found += 1
            }
            each(recording, finding)
        }
        return found
    }

    suspend fun releaseLeft(byClient: String) {
        try {
            api.delete<Unit>(
                listOf("api", "v1", "playback", "leases"),
                query = listOf(QueryParam(name = "client", value = byClient))
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        }
    }

    private suspend fun begin(
        recordingId: String,
        sourceId: String,
        client: String?,
        requestId: String?
    ): LeaseWire {
        val path = listOf("api", "v1", "playback", "leases")
        val body: JsonObject = buildJsonObject {
            put("recording_id", recordingId)
            put("source_id", sourceId)
            if (client != null) put("client", client)
            if (requestId != null) put("request_id", requestId)
        }
        return try {
            api.post(path, body)
        } catch (error: HitoAPI.Problem.NoAnswer) {
            if (requestId != null) {
                api.post(path, body)
            } else {
                throw error
            }
        }
    }

    suspend fun sources(recordingId: String): List<PlaybackSource> {
        val seen = HashMap<String, Int>()
        val ordinals = mapOf(2 to "second", 3 to "third", 4 to "fourth", 5 to "fifth")
        return listed(recordingId).map { source ->
            val name = source.providerLabel ?: source.label
            val key = source.provider ?: source.label
            val count = (seen[key] ?: 0) + 1
            seen[key] = count
            val ordinal = ordinals[count]?.let { "$it match" } ?: "match $count"
            val label = if (count == 1) name else "$name, $ordinal"
            PlaybackSource(
                id = source.id,
                label = label,
                provider = source.provider ?: "",
                ready = source.ready,
                bestGuess = source.matchKind == "best_guess"
            )
        }
    }

    suspend fun prepare(recordingId: String, source: String): AudioRequest {
        val attempted = HashSet<String>()
        return prepareInternal(
            recordingId = recordingId,
            allowingSourceFallback = true,
            attempted = attempted,
            include = { it.id == source }
        )
    }

    suspend fun renew(audio: AudioRequest): AudioRequest {
        return try {
            api.get<LeaseWire>(listOf("api", "v1", "playback", "leases", audio.leaseId))
            audio
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) {
                prepare(audio.recordingId, source = audio.sourceId)
            } else {
                throw error
            }
        }
    }

    suspend fun release(leaseId: String) {
        try {
            api.delete<Unit>(listOf("api", "v1", "playback", "leases", leaseId))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        }
    }

    private suspend fun listed(recordingId: String): List<SourceWire> =
        api.get(listOf("api", "v1", "recordings", recordingId, "playback-sources"))

    suspend fun acquire(
        recordingId: String,
        skipping: Set<String> = emptySet(),
        allowingSourceFallback: Boolean = true
    ): AudioRequest {
        val attempted = skipping.toMutableSet()
        return try {
            prepareInternal(
                recordingId = recordingId,
                allowingSourceFallback = allowingSourceFallback,
                attempted = attempted
            )
        } catch (_: Problem.NoReadySource) {
            if (!SourceFallback.allows(tried = attempted.size, enabled = allowingSourceFallback)) {
                throw Problem.NoReadySource
            }
            val lookupResult = lookup(recording = recordingId, request = UUID.randomUUID())
            if (lookupResult.finding is Finding.NotFound) {
                throw Problem.NotFound(lookupResult.finding.reason, retryable = lookupResult.retryable)
            }
            prepareInternal(
                recordingId = recordingId,
                allowingSourceFallback = allowingSourceFallback,
                attempted = attempted
            )
        }
    }

    suspend fun prepare(
        recordingId: String,
        skipping: Set<String> = emptySet(),
        allowingSourceFallback: Boolean = true
    ): AudioRequest {
        val attempted = skipping.toMutableSet()
        return prepareInternal(
            recordingId = recordingId,
            allowingSourceFallback = allowingSourceFallback,
            attempted = attempted
        )
    }

    private suspend fun prepareInternal(
        recordingId: String,
        allowingSourceFallback: Boolean,
        attempted: MutableSet<String>,
        include: (SourceWire) -> Boolean = { true }
    ): AudioRequest {
        val sources = listed(recordingId)
        var inconclusive: HitoAPI.Problem? = null
        for (source in sources) {
            if (!source.ready || !include(source)) continue
            if (!SourceFallback.allows(tried = attempted.size, enabled = allowingSourceFallback)) break
            if (attempted.contains(source.id)) continue
            coroutineContext.ensureActive()
            attempted.add(source.id)
            val lease = try {
                begin(
                    recordingId = recordingId,
                    sourceId = source.id,
                    client = client,
                    requestId = client?.let { UUID.randomUUID().toString().lowercase() }
                )
            } catch (error: HitoAPI.Problem.Refused) {
                if (error.status == 404 || error.status == 409) {
                    if (!allowingSourceFallback) throw Problem.NoReadySource
                    continue
                }
                throw error
            } catch (error: HitoAPI.Problem.Unexpected) {
                if (error.status == 502 && allowingSourceFallback) {
                    inconclusive = error
                    continue
                }
                throw error
            }
            return AudioRequest(
                leaseId = lease.id,
                recordingId = recordingId,
                sourceId = source.id,
                sourceLabel = source.providerLabel ?: source.label,
                url = api.address.url(listOf("api", "v1", "playback", "leases", lease.id, "audio")),
                headers = api.authorization
            )
        }
        if (inconclusive != null) throw inconclusive
        throw Problem.NoReadySource
    }
}
