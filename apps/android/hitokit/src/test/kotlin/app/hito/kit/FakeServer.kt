package app.hito.kit

import app.hito.kit.api.HitoJson
import java.io.IOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

class FakeServer(
    val routes: Map<String, Answer>,
    val failures: Map<String, Failure> = emptyMap()
) {
    sealed class Answer {
        data class Json(val status: Int, val body: String) : Answer()
        data class Headed(val status: Int, val body: String, val headers: Map<String, String>) : Answer()
        data class Text(val status: Int, val body: String) : Answer()
        data class Redirect(val location: String) : Answer()
        data object Acknowledging : Answer()
        data class Sequence(val answers: List<Answer>) : Answer()
    }

    enum class Failure {
        CANNOT_CONNECT_TO_HOST,
        SECURE_CONNECTION_FAILED,
        TIMED_OUT,
        TOO_MANY_REDIRECTS,
        CERTIFICATE_UNTRUSTED,
        CANNOT_FIND_HOST,
        DNS_LOOKUP_FAILED,
        NETWORK_CONNECTION_LOST,
        NOT_CONNECTED_TO_INTERNET,
        CANCELLED,
        UNKNOWN;

        fun toException(): IOException = when (this) {
            CANNOT_CONNECT_TO_HOST -> ConnectException("Failed to connect to host")
            SECURE_CONNECTION_FAILED -> SSLHandshakeException("TLS handshake failed")
            TIMED_OUT -> SocketTimeoutException("Read timed out")
            TOO_MANY_REDIRECTS -> ProtocolException("Too many follow-up requests: 21")
            CERTIFICATE_UNTRUSTED -> SSLPeerUnverifiedException("Server certificate untrusted")
            CANNOT_FIND_HOST, DNS_LOOKUP_FAILED, NOT_CONNECTED_TO_INTERNET -> UnknownHostException("Unable to resolve host")
            NETWORK_CONNECTION_LOST -> SocketException("Connection reset")
            CANCELLED -> IOException("Canceled")
            UNKNOWN -> IOException("Unknown network error")
        }
    }

    data class Request(
        val line: String,
        val method: String,
        val url: HttpUrl,
        val query: String?,
        val headers: Headers,
        val body: ByteArray?,
        val cacheControl: String?
    ) {
        val authorization: String?
            get() = header("authorization")

        fun header(name: String): String? = headers[name]

        val bodyText: String?
            get() = body?.toString(Charsets.UTF_8)

        val jsonObject: JsonObject?
            get() = bodyText?.let {
                try {
                    HitoJson.parseToJsonElement(it) as? JsonObject
                } catch (_: Exception) {
                    null
                }
            }

        val json: Map<String, String>?
            get() = jsonObject?.mapValues { (_, value) ->
                (value as? JsonPrimitive)?.content ?: value.toString()
            }?.takeIf { obj ->
                jsonObject?.values?.all { it is JsonPrimitive && it.isString } == true
            }
    }

    private val id: String = UUID.randomUUID().toString()
    private val lock = Any()
    private val recorded = mutableListOf<Request>()

    val requests: List<Request>
        get() = synchronized(lock) { recorded.toList() }

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val original = chain.request()
            val url = original.url
            val method = original.method
            val origin = originOf(url)
            val path = url.encodedPath
            val full = "$method $origin$path"
            val short = "$method $path"
            val usesFullLines = routes.keys.any { it.contains("://") } || failures.isNotEmpty()
            val bodyBytes = readBody(original.body)

            val (failure, recordedLine, seenCount) = synchronized(lock) {
                val line = if (usesFullLines) full else short
                recorded.add(
                    Request(
                        line = line,
                        method = method,
                        url = url,
                        query = url.encodedQuery,
                        headers = original.headers,
                        body = bodyBytes,
                        cacheControl = original.header("Cache-Control")
                    )
                )
                val f = failures["$origin$path"] ?: failures[origin]
                val count = recorded.count { it.line == line }
                Triple(f, line, count)
            }

            if (failure != null) {
                if (failure == Failure.CANCELLED) {
                    chain.call().cancel()
                }
                throw failure.toException()
            }

            val targetUrl = sharedServer.url(path).newBuilder()
                .encodedQuery(url.encodedQuery)
                .build()

            val rewrittenBuilder = original.newBuilder()
                .url(targetUrl)
                .header(ROUTING_HEADER, id)
                .header(FULL_LINE_HEADER, full)
                .header(SHORT_LINE_HEADER, short)
                .header(SEEN_COUNT_HEADER, seenCount.toString())

            val response = chain.proceed(rewrittenBuilder.build())
            response.newBuilder().request(original).build()
        })
        .build()

    init {
        servers[id] = this
    }

    private fun dispatch(recordedRequest: RecordedRequest): MockResponse {
        val full = recordedRequest.getHeader(FULL_LINE_HEADER) ?: ""
        val short = recordedRequest.getHeader(SHORT_LINE_HEADER) ?: ""
        val seenCount = recordedRequest.getHeader(SEEN_COUNT_HEADER)?.toIntOrNull() ?: 1
        val routed = routes[full] ?: routes[short] ?: Answer.Text(404, "not found")
        val resolved = when (routed) {
            is Answer.Sequence -> {
                val answers = routed.answers
                if (answers.isEmpty()) Answer.Text(404, "not found")
                else answers.getOrElse(seenCount - 1) { answers.last() }
            }
            else -> routed
        }
        if (resolved is Answer.Redirect) {
            return MockResponse()
                .setResponseCode(302)
                .addHeader("Location", resolved.location)
        }
        val echoed = if (resolved is Answer.Acknowledging) {
            val bodyStr = recordedRequest.body.readUtf8()
            val ids = try {
                val obj = HitoJson.parseToJsonElement(bodyStr) as? JsonObject
                val ops = obj?.get("operations") as? JsonArray
                ops?.mapNotNull { item ->
                    (item as? JsonObject)?.get("id")?.jsonPrimitive?.content
                }.orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            val joined = ids.joinToString(",") { "\"$it\"" }
            Answer.Json(200, "{\"acknowledged\":[$joined]}")
        } else {
            resolved
        }

        val (status, body, headers) = when (echoed) {
            is Answer.Json -> Triple(echoed.status, echoed.body, mapOf("Content-Type" to "application/json"))
            is Answer.Headed -> Triple(
                echoed.status,
                echoed.body,
                mapOf("Content-Type" to "application/json") + echoed.headers
            )
            is Answer.Text -> Triple(echoed.status, echoed.body, mapOf("Content-Type" to "text/plain"))
            is Answer.Redirect, is Answer.Acknowledging, is Answer.Sequence ->
                Triple(500, "", emptyMap())
        }

        val builder = MockResponse()
            .setResponseCode(status)
            .setBody(body)
        for ((key, value) in headers) {
            builder.addHeader(key, value)
        }
        return builder
    }

    companion object {
        private const val ROUTING_HEADER = "X-Fake-Server"
        private const val FULL_LINE_HEADER = "X-Fake-Full"
        private const val SHORT_LINE_HEADER = "X-Fake-Short"
        private const val SEEN_COUNT_HEADER = "X-Fake-Seen"

        private val servers = ConcurrentHashMap<String, FakeServer>()

        private val sharedServer: MockWebServer by lazy {
            MockWebServer().apply {
                dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val id = request.getHeader(ROUTING_HEADER)
                        val server = id?.let { servers[it] }
                            ?: return MockResponse().setResponseCode(404).setBody("unknown server")
                        return server.dispatch(request)
                    }
                }
                start()
            }
        }

        private fun originOf(url: HttpUrl): String {
            val isDefaultPort = (url.scheme == "https" && url.port == 443) ||
                (url.scheme == "http" && url.port == 80)
            val portSuffix = if (isDefaultPort) "" else ":${url.port}"
            val hostPart = if (url.host.contains(":")) "[${url.host}]" else url.host
            return "${url.scheme}://$hostPart$portSuffix"
        }

        private fun readBody(body: RequestBody?): ByteArray? {
            if (body == null) return null
            val buffer = Buffer()
            body.writeTo(buffer)
            return buffer.readByteArray()
        }
    }
}
