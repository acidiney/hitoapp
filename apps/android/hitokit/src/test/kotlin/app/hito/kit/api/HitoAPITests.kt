package app.hito.kit.api

import app.hito.kit.FakeServer
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class HitoAPITests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    @Test
    fun mapsCredentialsRequiredAndProviderBusyCodes() = runTest {
        val credsFake = FakeServer(
            routes = mapOf(
                "GET /api/v1/test" to FakeServer.Answer.Json(400, """{"code":"plugin_credentials_required"}""")
            )
        )
        try {
            HitoAPI(address, "t1", credsFake.client).get<Unit>(listOf("api", "v1", "test"))
            fail("Expected CredentialsRequired")
        } catch (e: HitoAPI.Problem.CredentialsRequired) {
            assertEquals(HitoAPI.Problem.CredentialsRequired, e)
        }

        val busyFake = FakeServer(
            routes = mapOf(
                "GET /api/v1/test" to FakeServer.Answer.Json(429, """{"code":"provider_busy"}""")
            )
        )
        try {
            HitoAPI(address, "t1", busyFake.client).get<Unit>(listOf("api", "v1", "test"))
            fail("Expected ProviderBusy")
        } catch (e: HitoAPI.Problem.ProviderBusy) {
            assertEquals(HitoAPI.Problem.ProviderBusy, e)
        }
    }

    @Test
    fun getBytesDownloadsRawResponseWithAuthAndQuery() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/artwork" to FakeServer.Answer.Text(200, "PNG"))
        )
        val bytes = HitoAPI(address, "t1", fake.client).getBytes(
            listOf("api", "v1", "recordings", "r1", "artwork"),
            query = listOf(QueryParam("size", "large"))
        )
        assertArrayEquals("PNG".toByteArray(), bytes)
        assertEquals("Bearer t1", fake.requests.first().authorization)
        assertEquals("size=large", fake.requests.first().query)
    }
}
