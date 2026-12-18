package app.hito.kit.session

import app.hito.kit.FakeServer
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AccountSessionTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val sessionJson = """{"token":"session-token-1","user":{"id":"u1","username":"admin","admin":true}}"""

    @Test
    fun creatingTheAdministratorSignsIn() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/setup" to FakeServer.Answer.Json(201, sessionJson)))
        val signedIn = AccountSession(client = fake.client)
            .createAdministrator(at = address, username = "admin", password = "correct horse")
        assertEquals("session-token-1", signedIn.token)
        assertTrue(signedIn.user.admin)
        val request = fake.requests.first()
        assertEquals("1", request.header("x-hito-request"))
        assertEquals("application/json", request.header("content-type"))
        assertEquals(mapOf("username" to "admin", "password" to "correct horse"), request.json)
    }

    @Test
    fun signingInReturnsTheSessionToken() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/login" to FakeServer.Answer.Json(200, sessionJson)))
        val signedIn = AccountSession(client = fake.client)
            .signIn(at = address, username = "admin", password = "correct horse")
        assertEquals("session-token-1", signedIn.token)
        assertEquals(listOf("POST /api/v1/login"), fake.requests.map { it.line })
    }

    @Test
    fun aServerAlreadySetUpSendsThePersonToSignIn() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/setup" to FakeServer.Answer.Json(409, """{"error":"Setup is already complete"}"""))
        )
        try {
            AccountSession(client = fake.client)
                .createAdministrator(at = address, username = "admin", password = "correct horse")
            fail("Expected AlreadySetUp")
        } catch (e: AccountSession.Problem.AlreadySetUp) {
            assertEquals(AccountSession.Problem.AlreadySetUp, e)
        }
    }

    @Test
    fun wrongCredentialsAreReported() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/login" to FakeServer.Answer.Json(401, """{"error":"Invalid credentials"}"""))
        )
        try {
            AccountSession(client = fake.client)
                .signIn(at = address, username = "admin", password = "wrong")
            fail("Expected WrongCredentials")
        } catch (e: AccountSession.Problem.WrongCredentials) {
            assertEquals(AccountSession.Problem.WrongCredentials, e)
        }
    }

    @Test
    fun tooManyAttemptsAreReported() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/login" to FakeServer.Answer.Json(429, """{"error":"Too many attempts. Try again in a minute."}""")
            )
        )
        try {
            AccountSession(client = fake.client)
                .signIn(at = address, username = "admin", password = "wrong")
            fail("Expected TooManyAttempts")
        } catch (e: AccountSession.Problem.TooManyAttempts) {
            assertEquals("Too many attempts. Try again in a minute.", e.messageText)
        }
    }

    @Test
    fun aRefusedPasswordKeepsTheServersWords() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/setup" to FakeServer.Answer.Json(400, """{"error":"Use a password between 12 and 1024 bytes"}""")
            )
        )
        try {
            AccountSession(client = fake.client)
                .createAdministrator(at = address, username = "admin", password = "short")
            fail("Expected Refused")
        } catch (e: AccountSession.Problem.Refused) {
            assertEquals("Use a password between 12 and 1024 bytes", e.messageText)
        }
    }

    @Test
    fun noAnswerWhileSigningInIsReported() = runTest {
        val fake = FakeServer(
            routes = emptyMap(),
            failures = mapOf("http://192.168.1.20:8080" to FakeServer.Failure.CANNOT_CONNECT_TO_HOST)
        )
        try {
            AccountSession(client = fake.client)
                .signIn(at = address, username = "admin", password = "correct horse")
            fail("Expected NoAnswer")
        } catch (e: AccountSession.Problem.NoAnswer) {
            assertEquals(AccountSession.Problem.NoAnswer, e)
        }
    }

    @Test
    fun aSignedInRequestCarriesTheBearerToken() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/me" to FakeServer.Answer.Json(200, """{"id":"u1","username":"admin","admin":true}"""))
        )
        val user = AccountSession(client = fake.client)
            .currentUser(at = address, token = "session-token-1")
        assertEquals("admin", user.username)
        val request = fake.requests.first()
        assertEquals("Bearer session-token-1", request.authorization)
        assertTrue(request.cacheControl?.contains("no-cache") == true)
    }

    @Test
    fun defaultAccountSessionDoesNotKeepCookiesOrCachedResponses() {
        val client = AccountSession().client
        assertEquals(CookieJar.NO_COOKIES, client.cookieJar)
        assertNull(client.cache)
    }

    @Test
    fun signingOutEndsTheSessionOnTheServer() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/logout" to FakeServer.Answer.Text(204, "")))
        AccountSession(client = fake.client).signOut(at = address, token = "session-token-1")
        val request = fake.requests.first()
        assertEquals("POST /api/v1/logout", request.line)
        assertEquals("Bearer session-token-1", request.authorization)
        assertEquals("1", request.header("x-hito-request"))
    }

    @Test
    fun signingOutOfAnAlreadyEndedSessionSucceeds() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/logout" to FakeServer.Answer.Json(401, """{"error":"Sign in again"}"""))
        )
        AccountSession(client = fake.client).signOut(at = address, token = "expired")
    }

    @Test
    fun anExpiredSessionIsReported() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/me" to FakeServer.Answer.Json(401, """{"error":"Sign in again"}"""))
        )
        try {
            AccountSession(client = fake.client)
                .currentUser(at = address, token = "expired")
            fail("Expected SignedOut")
        } catch (e: AccountSession.Problem.SignedOut) {
            assertEquals(AccountSession.Problem.SignedOut, e)
        }
    }
}
