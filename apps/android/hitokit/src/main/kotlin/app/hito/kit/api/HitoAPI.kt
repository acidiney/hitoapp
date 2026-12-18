package app.hito.kit.api

import app.hito.kit.connection.ServerAddress
import app.hito.kit.connection.ServerConnection
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.serializer
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

val HitoJson: Json = Json {
    ignoreUnknownKeys = true
}

typealias JSONValue = JsonElement

data class QueryParam(
    val name: String,
    val value: String?
)

data class ApiResponse<T>(
    val value: T,
    val statusCode: Int,
    val headers: Headers
)

class RawResponse(
    val statusCode: Int,
    val headers: Headers,
    val body: ByteArray
)

@Serializable
data class Page<T>(
    val items: List<T>,
    val total: Int,
    val offset: Int
)

class HitoAPI(
    val address: ServerAddress,
    internal val token: String,
    internal val client: OkHttpClient = ServerConnection.defaultClient()
) {
    sealed class Problem : Exception() {
        data object SignedOut : Problem()
        data object Locked : Problem()
        data object NoAnswer : Problem()
        data object Certificate : Problem()
        data class Refused(val status: Int) : Problem()
        data class Unexpected(val status: Int) : Problem()
        data object CredentialsRequired : Problem()
        data object ProviderBusy : Problem()

        companion object {
            const val CREDENTIALS_MESSAGE: String =
                "This music service connection needs its credentials updated."
            const val PROVIDER_BUSY_MESSAGE: String =
                "The music service is busy. Press play to try again."
        }
    }

    data class Refusal(
        val status: Int,
        val reason: String?
    ) : Exception()

    @Serializable
    private data class Reason(val error: String)

    @Serializable
    private data class Coded(val code: String? = null)

    val authorization: Map<String, String>
        get() = mapOf("Authorization" to "Bearer $token")

    fun request(path: List<String>, query: List<QueryParam> = emptyList()): Request {
        val base = address.url(path)
        val url = if (query.isEmpty()) {
            base
        } else {
            val builder = base.newBuilder()
            for (item in query) {
                builder.addEncodedQueryParameter(
                    encodeQueryComponent(item.name),
                    item.value?.let(::encodeQueryComponent)
                )
            }
            builder.build()
        }
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .build()
    }

    suspend fun <T> get(
        path: List<String>,
        query: List<QueryParam> = emptyList(),
        deserializer: DeserializationStrategy<T>
    ): T {
        val req = request(path, query).newBuilder()
            .header("Accept", "application/json")
            .build()
        return send(req, deserializer)
    }

    suspend inline fun <reified T> get(
        path: List<String>,
        query: List<QueryParam> = emptyList()
    ): T = get(path, query, HitoJson.serializersModule.serializer())

    suspend fun <T> getWithResponse(
        path: List<String>,
        query: List<QueryParam> = emptyList(),
        deserializer: DeserializationStrategy<T>
    ): ApiResponse<T> {
        val req = request(path, query).newBuilder()
            .header("Accept", "application/json")
            .build()
        return exchange(req, deserializer)
    }

    suspend inline fun <reified T> getWithResponse(
        path: List<String>,
        query: List<QueryParam> = emptyList()
    ): ApiResponse<T> = getWithResponse(path, query, HitoJson.serializersModule.serializer())

    suspend fun getBytes(
        path: List<String>,
        query: List<QueryParam> = emptyList()
    ): ByteArray {
        val req = request(path, query).newBuilder()
            .build()
        val response = load(req)
        return when (response.statusCode) {
            in 200..299 -> response.body
            401 -> throw Problem.SignedOut
            423 -> throw Problem.Locked
            in 400..499 -> throw classifyClientError(response, explained = false)
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    suspend fun <B, T> post(
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>,
        deserializer: DeserializationStrategy<T>
    ): T = change("POST", path, body, serializer, deserializer, explained = false)

    suspend inline fun <reified B, reified T> post(
        path: List<String>,
        body: B
    ): T = post(
        path,
        body,
        HitoJson.serializersModule.serializer(),
        HitoJson.serializersModule.serializer()
    )

    suspend inline fun <reified T> postEmpty(path: List<String>): T =
        post<String?, T>(path, null)

    suspend fun <B, T> postExplained(
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>,
        deserializer: DeserializationStrategy<T>
    ): T = change("POST", path, body, serializer, deserializer, explained = true)

    suspend inline fun <reified B, reified T> postExplained(
        path: List<String>,
        body: B
    ): T = postExplained(
        path,
        body,
        HitoJson.serializersModule.serializer(),
        HitoJson.serializersModule.serializer()
    )

    suspend fun <B, T> put(
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>,
        deserializer: DeserializationStrategy<T>
    ): T = change("PUT", path, body, serializer, deserializer, explained = false)

    suspend inline fun <reified B, reified T> put(
        path: List<String>,
        body: B
    ): T = put(
        path,
        body,
        HitoJson.serializersModule.serializer(),
        HitoJson.serializersModule.serializer()
    )

    suspend inline fun <reified T> putEmpty(path: List<String>): T =
        put<String?, T>(path, null)

    suspend fun <T> delete(
        path: List<String>,
        query: List<QueryParam> = emptyList(),
        deserializer: DeserializationStrategy<T>
    ): T {
        val req = request(path, query).newBuilder()
            .delete()
            .header("x-hito-request", "1")
            .header("Accept", "application/json")
            .build()
        return send(req, deserializer)
    }

    suspend inline fun <reified T> delete(
        path: List<String>,
        query: List<QueryParam> = emptyList()
    ): T = delete(path, query, HitoJson.serializersModule.serializer())

    suspend fun <B, T> delete(
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>,
        deserializer: DeserializationStrategy<T>
    ): T = change("DELETE", path, body, serializer, deserializer, explained = false)

    suspend inline fun <reified B, reified T> delete(
        path: List<String>,
        body: B
    ): T = delete(
        path,
        body,
        HitoJson.serializersModule.serializer(),
        HitoJson.serializersModule.serializer()
    )

    suspend fun <B> deleteNoContent(
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>
    ) {
        val payload = HitoJson.encodeToString(serializer, body).toRequestBody(JSON_MEDIA_TYPE)
        val req = request(path).newBuilder()
            .method("DELETE", payload)
            .header("x-hito-request", "1")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        val response = exchange(req, Unit.let { HitoJson.serializersModule.serializer<Unit>() })
        if (response.statusCode != 204) {
            throw Problem.Unexpected(response.statusCode)
        }
    }

    suspend inline fun <reified B> deleteNoContent(
        path: List<String>,
        body: B
    ) {
        deleteNoContent(path, body, HitoJson.serializersModule.serializer())
    }

    suspend fun <T> upload(
        path: List<String>,
        bytes: ByteArray,
        deserializer: DeserializationStrategy<T>
    ): T {
        val req = request(path).newBuilder()
            .put(bytes.toRequestBody(OCTET_STREAM_MEDIA_TYPE))
            .header("x-hito-request", "1")
            .header("Content-Type", "application/octet-stream")
            .header("Accept", "application/json")
            .build()
        return send(req, deserializer)
    }

    suspend inline fun <reified T> upload(
        path: List<String>,
        bytes: ByteArray
    ): T = upload(path, bytes, HitoJson.serializersModule.serializer())

    suspend fun <B> answer(
        method: String,
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>
    ): RawResponse {
        val payload = HitoJson.encodeToString(serializer, body).toRequestBody(JSON_MEDIA_TYPE)
        val req = request(path).newBuilder()
            .method(method, payload)
            .header("x-hito-request", "1")
            .header("Content-Type", "application/json")
            .build()
        return load(req)
    }

    suspend inline fun <reified B> answer(
        method: String,
        path: List<String>,
        body: B
    ): RawResponse = answer(method, path, body, HitoJson.serializersModule.serializer())

    suspend fun head(
        path: List<String>,
        query: List<QueryParam> = emptyList()
    ): RawResponse {
        val req = request(path, query).newBuilder()
            .head()
            .build()
        val response = load(req)
        return when (response.statusCode) {
            401 -> throw Problem.SignedOut
            423 -> throw Problem.Locked
            else -> response
        }
    }

    private suspend fun <B, T> change(
        method: String,
        path: List<String>,
        body: B,
        serializer: SerializationStrategy<B>,
        deserializer: DeserializationStrategy<T>,
        explained: Boolean
    ): T {
        val payload = HitoJson.encodeToString(serializer, body).toRequestBody(JSON_MEDIA_TYPE)
        val req = request(path).newBuilder()
            .method(method, payload)
            .header("x-hito-request", "1")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        return send(req, deserializer, explained)
    }

    private suspend fun <T> send(
        request: Request,
        deserializer: DeserializationStrategy<T>,
        explained: Boolean = false
    ): T = exchange(request, deserializer, explained).value

    private suspend fun <T> exchange(
        request: Request,
        deserializer: DeserializationStrategy<T>,
        explained: Boolean = false
    ): ApiResponse<T> {
        val response = load(request)
        when (response.statusCode) {
            in 200..299 -> {
                if (deserializer.descriptor.serialName == "kotlin.Unit") {
                    @Suppress("UNCHECKED_CAST")
                    return ApiResponse(Unit as T, response.statusCode, response.headers)
                }
                val value = try {
                    HitoJson.decodeFromString(deserializer, response.body.toString(Charsets.UTF_8))
                } catch (_: Exception) {
                    throw Problem.Unexpected(response.statusCode)
                }
                return ApiResponse(value, response.statusCode, response.headers)
            }
            401 -> throw Problem.SignedOut
            423 -> throw Problem.Locked
            in 400..499 -> throw classifyClientError(response, explained)
            else -> throw Problem.Unexpected(response.statusCode)
        }
    }

    private fun classifyClientError(response: RawResponse, explained: Boolean): Throwable {
        val text = response.body.toString(Charsets.UTF_8)
        val code = try {
            HitoJson.decodeFromString(Coded.serializer(), text).code
        } catch (_: Exception) {
            null
        }
        return when {
            code == "plugin_credentials_required" -> Problem.CredentialsRequired
            code == "provider_busy" -> Problem.ProviderBusy
            explained -> {
                val reason = try {
                    HitoJson.decodeFromString(Reason.serializer(), text).error
                } catch (_: Exception) {
                    null
                }
                Refusal(response.statusCode, reason)
            }
            else -> Problem.Refused(response.statusCode)
        }
    }

    private suspend fun load(request: Request): RawResponse =
        try {
            ServerConnection.load(request, client, staying = address, timeoutSeconds = 20L)
        } catch (_: ServerConnection.Problem.Certificate) {
            throw Problem.Certificate
        } catch (_: ServerConnection.Problem) {
            throw Problem.NoAnswer
        }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val OCTET_STREAM_MEDIA_TYPE = "application/octet-stream".toMediaType()

        private fun encodeQueryComponent(value: String): String {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val out = StringBuilder(bytes.size)
            for (b in bytes) {
                val c = b.toInt() and 0xFF
                val isUnreserved = (c in 'a'.code..'z'.code) ||
                    (c in 'A'.code..'Z'.code) ||
                    (c in '0'.code..'9'.code) ||
                    c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
                if (isUnreserved) {
                    out.append(c.toChar())
                } else {
                    out.append('%')
                    out.append("0123456789ABCDEF"[c ushr 4])
                    out.append("0123456789ABCDEF"[c and 0x0F])
                }
            }
            return out.toString()
        }
    }
}
