package app.hito.kit.session

import app.hito.kit.api.HitoJson
import app.hito.kit.api.RawResponse
import app.hito.kit.connection.ServerAddress
import app.hito.kit.connection.ServerConnection
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class User(
    val id: String,
    val username: String,
    val admin: Boolean,
    @SerialName("display_name")
    val displayName: String? = null,
    @SerialName("avatar_version")
    val avatarVersion: String? = null
)

@Serializable
data class SignedIn(
    val token: String,
    val user: User
)

@Serializable
data class LockStatus(
    @SerialName("pin_enabled")
    val pinEnabled: Boolean,
    @SerialName("idle_minutes")
    val idleMinutes: Int,
    val locked: Boolean
)

enum class UnlockResult {
    UNLOCKED,
    WRONG_PIN,
    SIGNED_OUT
}

class AccountSession(
    internal val client: OkHttpClient = defaultClient()
) {
    sealed class Problem : Exception() {
        data object Locked : Problem()
        data object AlreadySetUp : Problem()
        data object WrongCredentials : Problem()
        data class TooManyAttempts(val messageText: String) : Problem()
        data class Refused(val messageText: String) : Problem()
        data object SignedOut : Problem()
        data object NoAnswer : Problem()
        data object Certificate : Problem()
        data class Unexpected(val status: Int) : Problem()
    }

    @Serializable
    private data class ServerError(val error: String)

    @Serializable
    private data class CredentialsBody(
        val username: String,
        val password: String
    )

    @Serializable
    private data class PinBody(val pin: String)

    suspend fun createAdministrator(
        at: ServerAddress,
        username: String,
        password: String
    ): SignedIn = submit("api/v1/setup", at, username, password, success = 201)

    suspend fun signIn(
        at: ServerAddress,
        username: String,
        password: String
    ): SignedIn = submit("api/v1/login", at, username, password, success = 200)

    suspend fun currentUser(at: ServerAddress, token: String): User {
        val request = Request.Builder()
            .url(at.url("api/v1/me"))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()
        val response = load(request, at, timeoutSeconds = 15L)
        return when (response.statusCode) {
            200 -> decode(serializer<User>(), response)
            401, 403 -> throw Problem.SignedOut
            423 -> throw Problem.Locked
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    suspend fun lockStatus(at: ServerAddress, token: String): LockStatus {
        val request = Request.Builder()
            .url(at.url("api/v1/account/lock"))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()
        val response = load(request, at, timeoutSeconds = 15L)
        return when (response.statusCode) {
            200 -> decode(serializer<LockStatus>(), response)
            401, 403 -> throw Problem.SignedOut
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    suspend fun recordActivity(at: ServerAddress, token: String): LockStatus {
        val request = Request.Builder()
            .url(at.url("api/v1/account/activity"))
            .post(ByteArray(0).toRequestBody(null))
            .header("Authorization", "Bearer $token")
            .header("x-hito-request", "1")
            .header("Accept", "application/json")
            .build()
        val response = load(request, at, timeoutSeconds = 15L)
        return when (response.statusCode) {
            200 -> decode(serializer<LockStatus>(), response)
            401, 403 -> throw Problem.SignedOut
            423 -> throw Problem.Locked
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    suspend fun unlock(at: ServerAddress, token: String, pin: String): UnlockResult {
        val payload = HitoJson.encodeToString(PinBody.serializer(), PinBody(pin))
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(at.url("api/v1/account/unlock"))
            .post(payload)
            .header("Authorization", "Bearer $token")
            .header("x-hito-request", "1")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        val response = load(request, at, timeoutSeconds = 15L)
        return when (response.statusCode) {
            200 -> if (decode(serializer<LockStatus>(), response).locked) UnlockResult.WRONG_PIN else UnlockResult.UNLOCKED
            401, 403 -> UnlockResult.SIGNED_OUT
            400, 422 -> UnlockResult.WRONG_PIN
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    suspend fun signOut(at: ServerAddress, token: String) {
        val request = Request.Builder()
            .url(at.url("api/v1/logout"))
            .post(ByteArray(0).toRequestBody(null))
            .header("Authorization", "Bearer $token")
            .header("x-hito-request", "1")
            .build()
        val response = load(request, at, timeoutSeconds = 10L)
        if (response.statusCode !in 200..299 && response.statusCode != 401) {
            throw Problem.Unexpected(response.statusCode)
        }
    }

    private suspend fun submit(
        path: String,
        address: ServerAddress,
        username: String,
        password: String,
        success: Int
    ): SignedIn {
        val payload = HitoJson.encodeToString(
            CredentialsBody.serializer(),
            CredentialsBody(username, password)
        ).toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(address.url(path))
            .post(payload)
            .header("x-hito-request", "1")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        val response = load(request, address, timeoutSeconds = 15L)
        val message = try {
            HitoJson.decodeFromString(ServerError.serializer(), response.body.toString(Charsets.UTF_8)).error
        } catch (_: Exception) {
            null
        }
        return when (response.statusCode) {
            success -> decode(serializer<SignedIn>(), response)
            401 -> throw Problem.WrongCredentials
            409 -> throw Problem.AlreadySetUp
            429 -> throw Problem.TooManyAttempts(message ?: "Too many attempts. Try again in a minute.")
            400, 422 -> throw Problem.Refused(message ?: "The server refused this.")
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    private suspend fun load(
        request: Request,
        address: ServerAddress,
        timeoutSeconds: Long
    ): RawResponse =
        try {
            ServerConnection.load(request, client, staying = address, timeoutSeconds = timeoutSeconds)
        } catch (_: ServerConnection.Problem.Certificate) {
            throw Problem.Certificate
        } catch (_: ServerConnection.Problem) {
            throw Problem.NoAnswer
        }

    private fun <T> decode(deserializer: DeserializationStrategy<T>, response: RawResponse): T =
        try {
            HitoJson.decodeFromString(deserializer, response.body.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            throw Problem.Unexpected(response.statusCode)
        }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .build()
    }
}
