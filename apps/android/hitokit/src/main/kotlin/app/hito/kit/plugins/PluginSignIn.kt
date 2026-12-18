package app.hito.kit.plugins

import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddress
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object InstantEpochSecondsSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("InstantEpochSeconds", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeLong(value.epochSecond)
    }

    override fun deserialize(decoder: Decoder): Instant =
        Instant.ofEpochSecond(decoder.decodeLong())
}

class PluginSignIn(
    private val api: HitoAPI
) {
    @Serializable
    data class Verifier(
        val value: String = generate()
    ) {
        val hash: String
            get() {
                val digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.toByteArray(Charsets.UTF_8))
                return base64Url(digest)
            }

        companion object {
            private val random = SecureRandom()

            private fun generate(): String {
                val bytes = ByteArray(32)
                random.nextBytes(bytes)
                return base64Url(bytes)
            }

            internal fun base64Url(bytes: ByteArray): String =
                Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }

    @Serializable
    data class Attempt(
        val id: String,
        val connection: String,
        @Serializable(with = InstantEpochSecondsSerializer::class)
        val expires: Instant,
        val verifier: Verifier,
        var returnSecret: String? = null
    )

    data class Refused(val reason: String?) : Exception()

    class OnlyOnTheWeb : Exception() {
        override fun equals(other: Any?): Boolean = other is OnlyOnTheWeb
        override fun hashCode(): Int = OnlyOnTheWeb::class.hashCode()
    }

    enum class Outcome(val rawValue: String) {
        CONNECTED("connected"),
        DENIED("denied"),
        EXPIRED("expired"),
        CHANGED("changed"),
        USED("used"),
        INVALID("invalid"),
        PROVIDER_ERROR("provider_error"),
        EXCHANGE_FAILED("exchange_failed");

        fun problem(name: String): String? = when (this) {
            CONNECTED -> null
            DENIED -> "$name did not grant access. Nothing was connected."
            PROVIDER_ERROR -> "$name could not complete the sign-in. Try again."
            EXCHANGE_FAILED -> "$name did not accept the approval. Try again."
            EXPIRED -> "This sign-in expired. Try again."
            CHANGED -> "$name or your Hito sign-in changed while you were approving. Try again."
            USED -> "This sign-in was already used. Try again if you still need to connect."
            INVALID -> "This sign-in could not be confirmed. Try again."
        }

        companion object {
            fun fromRaw(raw: String): Outcome =
                entries.firstOrNull { it.rawValue == raw } ?: INVALID
        }
    }

    sealed class Resumption {
        data class Finished(val outcome: Outcome) : Resumption()
        data object Waiting : Resumption()
        data object NotReturned : Resumption()
        data object Ended : Resumption()
    }

    @Serializable
    private data class Start(
        val revision: Int,
        @SerialName("verifier_hash")
        val verifierHash: String
    )

    @Serializable
    private data class Begun(
        val id: String,
        @SerialName("authorization_url")
        val authorizationUrl: String,
        @SerialName("expires_at")
        val expiresAt: Long
    )

    @Serializable
    private data class Completion(
        val verifier: String,
        @SerialName("return_secret")
        val returnSecret: String
    )

    @Serializable
    private data class Result(val outcome: String)

    @Serializable
    private data class Status(val status: String)

    suspend fun begin(connection: String, revision: Int): Pair<Attempt, HttpUrl> {
        val verifier = Verifier()
        val begun = try {
            api.postExplained<Start, Begun>(
                listOf("api", "v1", "plugins", connection, "authorization"),
                Start(revision = revision, verifierHash = verifier.hash)
            )
        } catch (refusal: HitoAPI.Refusal) {
            if (refusal.status == 422 && refusal.reason == OLDER_SERVER) {
                throw OnlyOnTheWeb()
            }
            throw Refused(refusal.reason)
        }
        val url = begun.authorizationUrl.toHttpUrlOrNull()
            ?: throw HitoAPI.Problem.Refused(422)
        if (url.scheme != "https" && url.scheme != "http") {
            throw HitoAPI.Problem.Refused(422)
        }
        val attempt = Attempt(
            id = begun.id,
            connection = connection,
            expires = Instant.ofEpochSecond(begun.expiresAt),
            verifier = verifier
        )
        return attempt to url
    }

    suspend fun complete(attempt: Attempt, returnSecret: String): Outcome {
        val result = api.post<Completion, Result>(
            listOf("api", "v1", "plugins", attempt.connection, "authorization", attempt.id, "completion"),
            Completion(verifier = attempt.verifier.value, returnSecret = returnSecret)
        )
        return Outcome.fromRaw(result.outcome)
    }

    suspend fun resume(attempt: Attempt): Resumption {
        val found = try {
            api.get<Status>(listOf("api", "v1", "plugins", attempt.connection, "authorization", attempt.id))
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) return Resumption.Ended
            throw error
        }
        return when (found.status) {
            "pending" -> Resumption.NotReturned
            "returned" -> {
                val secret = attempt.returnSecret ?: return Resumption.Ended
                Resumption.Finished(complete(attempt, returnSecret = secret))
            }
            "completed" -> Resumption.Finished(Outcome.CONNECTED)
            "failed" -> Resumption.Ended
            else -> Resumption.Waiting
        }
    }

    companion object {
        const val CALLBACK_SCHEME: String = "hito"
        private const val OLDER_SERVER: String = "Request JSON does not match the expected fields"

        val delays: List<Double> = buildList {
            var delay = 1.0
            repeat(40) {
                add(delay)
                delay = minOf(delay * 1.5, 5.0)
            }
        }

        fun webSettings(on: ServerAddress): HttpUrl =
            on.url(listOf("settings")).newBuilder()
                .addQueryParameter("section", "plugins")
                .build()

        fun returnSecret(from: String, forAttempt: String): String? {
            val uri = try {
                URI(from)
            } catch (_: Exception) {
                return null
            }
            return returnSecret(uri, forAttempt)
        }

        fun returnSecret(from: URI, forAttempt: String): String? {
            if (from.scheme != CALLBACK_SCHEME ||
                from.host != "plugin-authorization" ||
                from.rawUserInfo != null ||
                from.port != -1 ||
                from.path != "/return" ||
                from.rawFragment != null
            ) {
                return null
            }
            val rawQuery = from.rawQuery ?: return null
            val items = rawQuery.split('&').mapNotNull { part ->
                if (part.isEmpty()) return@mapNotNull null
                val eq = part.indexOf('=')
                if (eq < 0) {
                    URLDecoder.decode(part, Charsets.UTF_8) to null
                } else {
                    val key = URLDecoder.decode(part.substring(0, eq), Charsets.UTF_8)
                    val value = URLDecoder.decode(part.substring(eq + 1), Charsets.UTF_8)
                    key to value
                }
            }
            val attempts = items.filter { it.first == "attempt" }
            val secrets = items.filter { it.first == "return" }
            if (attempts.size != 1 || attempts[0].second != forAttempt) return null
            if (secrets.size != 1) return null
            val secret = secrets[0].second
            return if (secret.isNullOrEmpty()) null else secret
        }
    }
}
