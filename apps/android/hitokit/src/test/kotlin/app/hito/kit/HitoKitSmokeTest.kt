package app.hito.kit

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class HitoKitSmokeTest {
    @Test
    fun serializationAndMockServerWork() = runTest {
        val info = HitoKit.buildInfo()
        val encoded = Json.encodeToString(info)
        val decoded = Json.decodeFromString<HitoKitBuild>(encoded)
        assertEquals(info, decoded)
        assertEquals("hito", decoded.callbackScheme)

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.start()
        try {
            val client = OkHttpClient()
            val request = Request.Builder().url(server.url("/health")).build()
            client.newCall(request).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("ok", response.body?.string())
            }
        } finally {
            server.shutdown()
        }
    }
}
