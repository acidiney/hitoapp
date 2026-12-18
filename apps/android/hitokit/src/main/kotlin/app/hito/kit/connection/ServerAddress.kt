package app.hito.kit.connection

import java.net.URI
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
data class ServerAddress(
    val origin: String
) {
    val httpUrl: HttpUrl
        get() = origin.toHttpUrl()

    val isEncrypted: Boolean
        get() = httpUrl.isHttps

    val scheme: String
        get() = httpUrl.scheme

    val host: String
        get() = httpUrl.host

    fun url(path: String): HttpUrl {
        val clean = path.trimStart('/')
        return if (clean.isEmpty()) httpUrl else httpUrl.newBuilder().addPathSegments(clean).build()
    }

    fun url(segments: List<String>): HttpUrl {
        val builder = httpUrl.newBuilder()
        for (segment in segments) {
            builder.addPathSegment(segment)
        }
        return builder.build()
    }

    fun isSameServer(other: HttpUrl?): Boolean {
        if (other == null) return false
        return other.scheme == httpUrl.scheme && other.host == httpUrl.host && other.port == httpUrl.port
    }
}

class ServerAddressInput private constructor(
    val candidates: List<ServerAddress>,
    val display: String
) {
    sealed class Problem : Exception() {
        data object NotAnAddress : Problem()
    }

    companion object {
        fun parse(input: String): ServerAddressInput {
            val trimmed = input.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) {
                throw Problem.NotAnAddress
            }
            val typedScheme = trimmed.contains("://")
            val candidateString = if (typedScheme) trimmed else "https://$trimmed"
            val parsed = try {
                URI(candidateString)
            } catch (_: Exception) {
                throw Problem.NotAnAddress
            }
            val scheme = parsed.scheme?.lowercase() ?: throw Problem.NotAnAddress
            if (scheme != "http" && scheme != "https") throw Problem.NotAnAddress
            if (parsed.rawUserInfo != null) throw Problem.NotAnAddress
            val rawHost = parsed.host?.lowercase() ?: throw Problem.NotAnAddress
            val cleanHost = rawHost.trim('[', ']')
            if (!isValidHost(rawHost)) throw Problem.NotAnAddress
            val explicitPort = parsed.port
            if (explicitPort != -1 && explicitPort !in 1..65535) throw Problem.NotAnAddress

            val schemes = if (typedScheme) listOf(scheme) else listOf("https", "http")
            val candidates = schemes.map { candidateScheme ->
                val url = try {
                    HttpUrl.Builder()
                        .scheme(candidateScheme)
                        .host(cleanHost)
                        .apply {
                            if (explicitPort != -1) port(explicitPort)
                        }
                        .build()
                } catch (_: Exception) {
                    throw Problem.NotAnAddress
                }
                ServerAddress(url.toString().trimEnd('/'))
            }
            val displayHost = if (cleanHost.contains(':')) "[$cleanHost]" else cleanHost
            val display = if (explicitPort != -1) "$displayHost:$explicitPort" else displayHost
            return ServerAddressInput(candidates = candidates, display = display)
        }

        internal fun isValidHost(host: String): Boolean {
            if (host.startsWith("[") || host.contains(":")) {
                val inner = host.trim('[', ']')
                return inner.contains(":") && inner.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
            }
            val labels = host.split('.')
            return labels.all { label ->
                label.isNotEmpty() &&
                    label.length <= 63 &&
                    !label.startsWith("-") &&
                    !label.endsWith("-") &&
                    label.all { ch -> ch.code < 128 && (ch.isLetterOrDigit() || ch == '-') }
            }
        }
    }
}
