package app.hito.kit.connection

import app.hito.kit.api.HitoJson
import app.hito.kit.api.RawResponse
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathBuilderException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

enum class NextStep {
    CREATE_ADMINISTRATOR,
    SIGN_IN
}

data class FoundServer(
    val address: ServerAddress,
    val next: NextStep
)

class ServerConnection(
    private val client: OkHttpClient = defaultClient(),
    private val userAgent: String = ServerConnection.userAgent
) {
    sealed class Problem : Exception() {
        data object NoAnswer : Problem()
        data object Certificate : Problem()
        data object NotHito : Problem()
        data object NotReady : Problem()
        data class ServerTooOld(val version: String?) : Problem()
        data object AppTooOld : Problem()
    }

    @Serializable
    private data class Health(
        val ready: Boolean,
        val version: String? = null,
        @SerialName("api_level")
        val apiLevel: Int? = null,
        @SerialName("min_client_api_level")
        val minClientApiLevel: Int? = null
    )

    @Serializable
    private data class SetupStatus(
        @SerialName("needs_setup")
        val needsSetup: Boolean
    )

    suspend fun find(input: ServerAddressInput): FoundServer {
        var last: Problem = Problem.NoAnswer
        for (address in input.candidates) {
            currentCoroutineContext().ensureActive()
            val health = try {
                read(address.url("health"), address, serializer<Health>())
            } catch (_: Problem.NoAnswer) {
                last = Problem.NoAnswer
                continue
            }
            return FoundServer(address = address, next = nextStep(address, health))
        }
        throw last
    }

    suspend fun check(address: ServerAddress): NextStep {
        val health = read(address.url("health"), address, serializer<Health>())
        return nextStep(address, health)
    }

    private suspend fun nextStep(address: ServerAddress, health: Health): NextStep {
        if ((health.apiLevel ?: 0) < MIN_SERVER_API_LEVEL) {
            throw Problem.ServerTooOld(health.version)
        }
        if (API_LEVEL < (health.minClientApiLevel ?: 0)) {
            throw Problem.AppTooOld
        }
        if (!health.ready) {
            throw Problem.NotReady
        }
        val setup = read(address.url("api/v1/setup"), address, serializer<SetupStatus>())
        return if (setup.needsSetup) NextStep.CREATE_ADMINISTRATOR else NextStep.SIGN_IN
    }

    private suspend fun <T> read(
        url: okhttp3.HttpUrl,
        address: ServerAddress,
        deserializer: DeserializationStrategy<T>
    ): T {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        val response = load(request, client, address, timeoutSeconds = 10L, userAgent = userAgent)
        if (response.statusCode != 200) throw Problem.NotHito
        return try {
            HitoJson.decodeFromString(deserializer, response.body.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            throw Problem.NotHito
        }
    }

    companion object {
        const val API_LEVEL: Int = 1
        const val MIN_SERVER_API_LEVEL: Int = 1
        const val DEFAULT_USER_AGENT: String = "HitoAndroid/0"
        private const val MAX_REDIRECTS: Int = 20

        @Volatile
        var userAgent: String = DEFAULT_USER_AGENT

        fun configureUserAgent(version: String) {
            val clean = version.trim().ifEmpty { "0" }
            userAgent = "HitoAndroid/$clean"
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .build()

        internal suspend fun load(
            request: Request,
            client: OkHttpClient,
            staying: ServerAddress,
            timeoutSeconds: Long = 20L,
            userAgent: String = Companion.userAgent
        ): RawResponse {
            val configuredClient = client.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .cookieJar(CookieJar.NO_COOKIES)
                .cache(null)
                .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .build()

            var current = request.newBuilder()
                .header("User-Agent", userAgent)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .build()

            for (hop in 0..MAX_REDIRECTS) {
                currentCoroutineContext().ensureActive()
                val response = executeCall(configuredClient, current)
                if (response.statusCode !in setOf(301, 302, 303, 307, 308)) {
                    return response
                }
                val location = response.headers["Location"] ?: return response
                val target = current.url.resolve(location) ?: return response
                if (!staying.isSameServer(target)) {
                    return response
                }
                if (hop == MAX_REDIRECTS) {
                    throw Problem.NotHito
                }
                val nextBuilder = current.newBuilder().url(target)
                if (response.statusCode == 303 ||
                    ((response.statusCode == 301 || response.statusCode == 302) &&
                        current.method != "GET" &&
                        current.method != "HEAD")
                ) {
                    nextBuilder.method("GET", null)
                    nextBuilder.removeHeader("Content-Type")
                    nextBuilder.removeHeader("Content-Length")
                    nextBuilder.removeHeader("Transfer-Encoding")
                }
                current = nextBuilder.build()
            }
            throw Problem.NotHito
        }

        private suspend fun executeCall(client: OkHttpClient, request: Request): RawResponse =
            suspendCancellableCoroutine { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation {
                    call.cancel()
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (call.isCanceled() || continuation.isCancelled) {
                            continuation.resumeWithException(CancellationException("Request cancelled", e))
                        } else {
                            continuation.resumeWithException(problem(e))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            val raw = response.use { res ->
                                val bytes = res.body?.bytes() ?: ByteArray(0)
                                RawResponse(
                                    statusCode = res.code,
                                    headers = res.headers,
                                    body = bytes
                                )
                            }
                            continuation.resume(raw)
                        } catch (e: IOException) {
                            if (call.isCanceled() || continuation.isCancelled) {
                                continuation.resumeWithException(CancellationException("Request cancelled", e))
                            } else {
                                continuation.resumeWithException(problem(e))
                            }
                        }
                    }
                })
            }

        internal fun problem(error: Throwable): Problem {
            if (isCertificateError(error)) {
                return Problem.Certificate
            }
            return when (error) {
                is SocketTimeoutException,
                is UnknownHostException,
                is ConnectException,
                is NoRouteToHostException,
                is SocketException,
                is InterruptedIOException,
                is EOFException,
                is SSLException -> Problem.NoAnswer
                is ProtocolException -> Problem.NotHito
                else -> Problem.NotHito
            }
        }

        private fun isCertificateError(error: Throwable?): Boolean {
            var current = error
            var depth = 0
            while (current != null && depth < 16) {
                if (current is SSLPeerUnverifiedException ||
                    current is CertificateException ||
                    current is CertPathValidatorException ||
                    current is CertPathBuilderException
                ) {
                    return true
                }
                current = current.cause
                depth += 1
            }
            return false
        }
    }
}
