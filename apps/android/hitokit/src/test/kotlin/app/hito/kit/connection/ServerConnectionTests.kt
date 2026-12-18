package app.hito.kit.connection

import app.hito.kit.FakeServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ServerConnectionTests {
    private val healthy: Map<String, FakeServer.Answer> = mapOf(
        "GET /health" to FakeServer.Answer.Json(200, """{"ready":true,"api_level":1,"min_client_api_level":1}"""),
        "GET /api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":false}""")
    )

    @Test
    fun aNewServerAsksForTheAdministrator() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET https://hito.home:8080/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET https://hito.home:8080/api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":true}""")
            )
        )
        val found = ServerConnection(client = fake.client).find(ServerAddressInput.parse("hito.home:8080"))
        assertEquals(NextStep.CREATE_ADMINISTRATOR, found.next)
        assertEquals("https://hito.home:8080", found.address.origin)
    }

    @Test
    fun aServerThatIsSetUpAsksToSignIn() = runTest {
        val fake = FakeServer(routes = healthy)
        val found = ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://music.example.com"))
        assertEquals(NextStep.SIGN_IN, found.next)
    }

    @Test
    fun withoutASchemeHttpIsTriedOnlyWhenHttpsDoesNotAnswer() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET http://192.168.1.20:8080/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET http://192.168.1.20:8080/api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":false}""")
            ),
            failures = mapOf("https://192.168.1.20:8080" to FakeServer.Failure.CANNOT_CONNECT_TO_HOST)
        )
        val found = ServerConnection(client = fake.client).find(ServerAddressInput.parse("192.168.1.20:8080"))
        assertEquals("http://192.168.1.20:8080", found.address.origin)
        assertEquals(
            listOf(
                "GET https://192.168.1.20:8080/health",
                "GET http://192.168.1.20:8080/health",
                "GET http://192.168.1.20:8080/api/v1/setup"
            ),
            fake.requests.map { it.line }
        )
    }

    @Test
    fun aPlainHttpServerAnsweringOnHttpsFallsBackToHttp() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET http://localhost:18091/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET http://localhost:18091/api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":true}""")
            ),
            failures = mapOf("https://localhost:18091" to FakeServer.Failure.SECURE_CONNECTION_FAILED)
        )
        val found = ServerConnection(client = fake.client).find(ServerAddressInput.parse("localhost:18091"))
        assertEquals("http://localhost:18091", found.address.origin)
        assertEquals(NextStep.CREATE_ADMINISTRATOR, found.next)
    }

    @Test
    fun onceHttpsAnswersASetupTimeoutIsNotRetriedOverHttp() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET https://hito.home/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET http://hito.home/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET http://hito.home/api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":false}""")
            ),
            failures = mapOf("https://hito.home/api/v1/setup" to FakeServer.Failure.TIMED_OUT)
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("hito.home"))
            fail("Expected NoAnswer")
        } catch (e: ServerConnection.Problem.NoAnswer) {
            assertEquals(ServerConnection.Problem.NoAnswer, e)
        }
        assertFalse(fake.requests.any { it.line.startsWith("GET http://") })
    }

    @Test
    fun aRedirectLoopOnHttpsIsAnAnswerNotASilence() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET http://hito.home/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET http://hito.home/api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":false}""")
            ),
            failures = mapOf("https://hito.home" to FakeServer.Failure.TOO_MANY_REDIRECTS)
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("hito.home"))
            fail("Expected NotHito")
        } catch (e: ServerConnection.Problem.NotHito) {
            assertEquals(ServerConnection.Problem.NotHito, e)
        }
        assertFalse(fake.requests.any { it.line.startsWith("GET http://") })
    }

    @Test
    fun aCertificateProblemOnHttpsIsNeverReplacedByHttp() = runTest {
        val fake = FakeServer(
            routes = healthy,
            failures = mapOf("https://hito.home" to FakeServer.Failure.CERTIFICATE_UNTRUSTED)
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("hito.home"))
            fail("Expected Certificate")
        } catch (e: ServerConnection.Problem.Certificate) {
            assertEquals(ServerConnection.Problem.Certificate, e)
        }
        assertEquals(listOf("GET https://hito.home/health"), fake.requests.map { it.line })
    }

    @Test
    fun aTypedHttpsAddressIsNeverRetriedOverHttp() = runTest {
        val fake = FakeServer(
            routes = healthy,
            failures = mapOf("https://hito.home" to FakeServer.Failure.CANNOT_CONNECT_TO_HOST)
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
            fail("Expected NoAnswer")
        } catch (e: ServerConnection.Problem.NoAnswer) {
            assertEquals(ServerConnection.Problem.NoAnswer, e)
        }
        assertEquals(1, fake.requests.size)
    }

    @Test
    fun somethingElseAnsweringIsNotHito() = runTest {
        val fake = FakeServer(routes = mapOf("GET https://192.168.1.1/health" to FakeServer.Answer.Text(200, "OK")))
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://192.168.1.1"))
            fail("Expected NotHito")
        } catch (e: ServerConnection.Problem.NotHito) {
            assertEquals(ServerConnection.Problem.NotHito, e)
        }
    }

    @Test
    fun aMissingSetupEndpointIsNotHito() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET https://hito.home/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET https://hito.home/api/v1/setup" to FakeServer.Answer.Text(404, "missing")
            )
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
            fail("Expected NotHito")
        } catch (e: ServerConnection.Problem.NotHito) {
            assertEquals(ServerConnection.Problem.NotHito, e)
        }
    }

    @Test
    fun aRedirectToAnotherHostIsNotFollowed() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET https://hito.home/health" to FakeServer.Answer.Redirect("https://elsewhere.example.com/health"),
                "GET https://elsewhere.example.com/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                )
            )
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
            fail("Expected NotHito")
        } catch (e: ServerConnection.Problem.NotHito) {
            assertEquals(ServerConnection.Problem.NotHito, e)
        }
        assertFalse(fake.requests.any { it.line.contains("elsewhere") })
    }

    @Test
    fun noAnswerOnEitherSchemeIsReported() = runTest {
        val fake = FakeServer(
            routes = emptyMap(),
            failures = mapOf(
                "https://hito.home:8080" to FakeServer.Failure.TIMED_OUT,
                "http://hito.home:8080" to FakeServer.Failure.CANNOT_FIND_HOST
            )
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("hito.home:8080"))
            fail("Expected NoAnswer")
        } catch (e: ServerConnection.Problem.NoAnswer) {
            assertEquals(ServerConnection.Problem.NoAnswer, e)
        }
    }

    @Test
    fun aServerWithoutApiLevelsIsTooOldAndNamesItsVersion() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET https://hito.home/health" to FakeServer.Answer.Json(200, """{"ready":true,"version":"0.3.0"}"""))
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
            fail("Expected ServerTooOld")
        } catch (e: ServerConnection.Problem.ServerTooOld) {
            assertEquals("0.3.0", e.version)
        }
    }

    @Test
    fun aServerThatNeedsANewerAppSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET https://hito.home/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":9,"min_client_api_level":9}"""
                )
            )
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
            fail("Expected AppTooOld")
        } catch (e: ServerConnection.Problem.AppTooOld) {
            assertEquals(ServerConnection.Problem.AppTooOld, e)
        }
    }

    @Test
    fun aServerStillStartingIsReported() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET https://hito.home/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":false,"api_level":1,"min_client_api_level":1}"""
                )
            )
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
            fail("Expected NotReady")
        } catch (e: ServerConnection.Problem.NotReady) {
            assertEquals(ServerConnection.Problem.NotReady, e)
        }
    }

    @Test
    fun checkingAKnownAddressAgainUsesOnlyThatAddress() = runTest {
        val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates.first()
        val fake = FakeServer(
            routes = mapOf(
                "GET http://192.168.1.20:8080/health" to FakeServer.Answer.Json(
                    200,
                    """{"ready":true,"api_level":1,"min_client_api_level":1}"""
                ),
                "GET http://192.168.1.20:8080/api/v1/setup" to FakeServer.Answer.Json(200, """{"needs_setup":false}""")
            )
        )
        val next = ServerConnection(client = fake.client).check(address)
        assertEquals(NextStep.SIGN_IN, next)
        assertEquals(
            listOf("GET http://192.168.1.20:8080/health", "GET http://192.168.1.20:8080/api/v1/setup"),
            fake.requests.map { it.line }
        )
    }

    @Test
    fun checkingSendsNoCredentials() = runTest {
        val fake = FakeServer(routes = healthy)
        ServerConnection(client = fake.client).find(ServerAddressInput.parse("https://hito.home"))
        assertTrue(fake.requests.all { it.authorization == null })
    }

    @Test
    fun cancellingStopsTheSearch() = runTest {
        val fake = FakeServer(
            routes = healthy,
            failures = mapOf("https://hito.home" to FakeServer.Failure.CANCELLED)
        )
        try {
            ServerConnection(client = fake.client).find(ServerAddressInput.parse("hito.home"))
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
        }
        assertEquals(1, fake.requests.size)
    }
}
