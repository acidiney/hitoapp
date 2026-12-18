package app.hito.kit.plugins

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.connection.ServerAddressInput
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PluginSignInTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val begun =
        """{"id":"a1","authorization_url":"https://provider.invalid/authorize?state=x","expires_at":1700000600}"""

    private fun signIn(fake: FakeServer): PluginSignIn =
        PluginSignIn(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun attempt(returnSecret: String? = "return-secret-1"): PluginSignIn.Attempt =
        PluginSignIn.Attempt(
            id = "a1",
            connection = "i1",
            expires = Instant.ofEpochSecond(1700000600),
            verifier = PluginSignIn.Verifier(value = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
            returnSecret = returnSecret
        )

    @Test
    fun eachAttemptGetsItsOwnLongURLSafeVerifier() {
        val first = PluginSignIn.Verifier()
        val second = PluginSignIn.Verifier()
        assertNotEquals(first, second)
        assertTrue(first.value.length >= 43)
        val allowed = ("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_").toSet()
        assertTrue(first.value.all { it in allowed })
    }

    @Test
    fun theVerifierHashIsUnpaddedBase64URLSHA256() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            PluginSignIn.Verifier(value = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk").hash
        )
    }

    @Test
    fun beginningSendsTheRevisionAndOnlyTheVerifierHash() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/plugins/i1/authorization" to FakeServer.Answer.Json(201, begun))
        )
        val (attempt, url) = signIn(fake).begin("i1", revision = 3)
        assertEquals("a1", attempt.id)
        assertEquals("i1", attempt.connection)
        assertEquals("https://provider.invalid/authorize?state=x".toHttpUrl(), url)
        assertEquals(Instant.ofEpochSecond(1700000600), attempt.expires)
        assertNull(attempt.returnSecret)
        val body = fake.requests.first().jsonObject!!
        assertEquals(setOf("revision", "verifier_hash"), body.keys)
        assertEquals(3, body["revision"]?.jsonPrimitive?.int)
        assertEquals(attempt.verifier.hash, body["verifier_hash"]?.jsonPrimitive?.content)
        val sent = fake.requests.first().bodyText!!
        assertFalse(sent.contains(attempt.verifier.value))
    }

    @Test
    fun aServerThatCannotStartSignInSaysWhy() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/authorization" to FakeServer.Answer.Json(
                    422,
                    """{"error":"Configure the public origin before connecting this provider"}"""
                )
            )
        )
        try {
            signIn(fake).begin("i1", revision = 3)
            fail("Expected Refused")
        } catch (e: PluginSignIn.Refused) {
            assertEquals("Configure the public origin before connecting this provider", e.reason)
        }
    }

    @Test
    fun aServerWithoutAppSignInSendsTheListenerToTheWeb() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/authorization" to FakeServer.Answer.Json(
                    422,
                    """{"error":"Request JSON does not match the expected fields"}"""
                )
            )
        )
        try {
            signIn(fake).begin("i1", revision = 3)
            fail("Expected OnlyOnTheWeb")
        } catch (e: PluginSignIn.OnlyOnTheWeb) {
            assertEquals(PluginSignIn.OnlyOnTheWeb(), e)
        }
    }

    @Test
    fun theWebFallbackOpensPluginSettingsOnTheSameServer() {
        assertEquals(
            "http://192.168.1.20:8080/settings?section=plugins".toHttpUrl(),
            PluginSignIn.webSettings(on = address)
        )
    }

    @Test
    fun theReturnIsAcceptedOnlyForTheAttemptThisAppStarted() {
        fun secret(text: String): String? = PluginSignIn.returnSecret(from = text, forAttempt = "a1")

        assertEquals("hito", PluginSignIn.CALLBACK_SCHEME)
        assertEquals("r-1_x", secret("hito://plugin-authorization/return?attempt=a1&return=r-1_x"))
        assertEquals("r-1_x", secret("hito://plugin-authorization/return?return=r-1_x&attempt=a1"))
        assertNull(secret("hito://plugin-authorization/return?attempt=a2&return=r-1_x"))
        assertNull(secret("hito://plugin-authorization/return?attempt=a1"))
        assertNull(secret("hito://plugin-authorization/return?attempt=a1&return="))
        assertNull(secret("hito://plugin-authorization/return?attempt=a1&attempt=a2&return=r-1_x"))
        assertNull(secret("hito://plugin-authorization/return?attempt=a1&return=r-1_x&return=r-2"))
        assertNull(secret("hito://elsewhere/return?attempt=a1&return=r-1_x"))
        assertNull(secret("hito://plugin-authorization/other?attempt=a1&return=r-1_x"))
        assertNull(secret("hito://plugin-authorization/return/extra?attempt=a1&return=r-1_x"))
        assertNull(secret("https://plugin-authorization/return?attempt=a1&return=r-1_x"))
        assertNull(secret("hito://user@plugin-authorization/return?attempt=a1&return=r-1_x"))
    }

    @Test
    fun completionSendsBothSecretsAndReadsTheOutcome() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/authorization/a1/completion" to FakeServer.Answer.Json(
                    200,
                    """{"outcome":"connected"}"""
                )
            )
        )
        val outcome = signIn(fake).complete(attempt(), returnSecret = "return-secret-1")
        assertEquals(PluginSignIn.Outcome.CONNECTED, outcome)
        val request = fake.requests.first()
        assertEquals("Bearer session-token-1", request.authorization)
        assertEquals(
            mapOf(
                "verifier" to "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
                "return_secret" to "return-secret-1"
            ),
            request.json
        )
    }

    @Test
    fun everyOutcomeIsReadAndExplained() = runTest {
        val names = listOf(
            "connected",
            "denied",
            "provider_error",
            "exchange_failed",
            "expired",
            "changed",
            "used",
            "invalid",
            "something_new"
        )
        val outcomes = mutableListOf<PluginSignIn.Outcome>()
        for (name in names) {
            val fake = FakeServer(
                routes = mapOf(
                    "POST /api/v1/plugins/i1/authorization/a1/completion" to FakeServer.Answer.Json(
                        200,
                        """{"outcome":"$name"}"""
                    )
                )
            )
            outcomes.add(signIn(fake).complete(attempt(), returnSecret = "return-secret-1"))
        }
        assertEquals(
            listOf(
                PluginSignIn.Outcome.CONNECTED,
                PluginSignIn.Outcome.DENIED,
                PluginSignIn.Outcome.PROVIDER_ERROR,
                PluginSignIn.Outcome.EXCHANGE_FAILED,
                PluginSignIn.Outcome.EXPIRED,
                PluginSignIn.Outcome.CHANGED,
                PluginSignIn.Outcome.USED,
                PluginSignIn.Outcome.INVALID,
                PluginSignIn.Outcome.INVALID
            ),
            outcomes
        )
        assertEquals(
            listOf(
                null,
                "Spotify did not grant access. Nothing was connected.",
                "Spotify could not complete the sign-in. Try again.",
                "Spotify did not accept the approval. Try again.",
                "This sign-in expired. Try again.",
                "Spotify or your Hito sign-in changed while you were approving. Try again.",
                "This sign-in was already used. Try again if you still need to connect.",
                "This sign-in could not be confirmed. Try again.",
                "This sign-in could not be confirmed. Try again."
            ),
            outcomes.map { it.problem("Spotify") }
        )
    }

    @Test
    fun aCompletionForAnotherSessionIsGone() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/authorization/a1/completion" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        try {
            signIn(fake).complete(attempt(), returnSecret = "return-secret-1")
            fail("Expected Refused(404)")
        } catch (e: HitoAPI.Problem.Refused) {
            assertEquals(404, e.status)
        }
    }

    @Test
    fun anAttemptSurvivesBeingKeptForARestart() {
        val kept = HitoJson.encodeToString(PluginSignIn.Attempt.serializer(), attempt())
        assertEquals(attempt(), HitoJson.decodeFromString(PluginSignIn.Attempt.serializer(), kept))
    }

    @Test
    fun afterARestartAReturnedAttemptIsFinishedWithTheKeptSecrets() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/plugins/i1/authorization/a1" to FakeServer.Answer.Json(
                    200,
                    """{"id":"a1","status":"returned","expires_at":1700000600}"""
                ),
                "POST /api/v1/plugins/i1/authorization/a1/completion" to FakeServer.Answer.Json(
                    200,
                    """{"outcome":"connected"}"""
                )
            )
        )
        assertEquals(PluginSignIn.Resumption.Finished(PluginSignIn.Outcome.CONNECTED), signIn(fake).resume(attempt()))
        assertEquals(
            listOf(
                "GET /api/v1/plugins/i1/authorization/a1",
                "POST /api/v1/plugins/i1/authorization/a1/completion"
            ),
            fake.requests.map { it.line }
        )
        assertEquals(
            mapOf(
                "verifier" to "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
                "return_secret" to "return-secret-1"
            ),
            fake.requests.last().json
        )
    }

    @Test
    fun checkingAnAttemptSaysWhetherToFinishWaitOrStartAgain() = runTest {
        suspend fun resumed(
            answer: FakeServer.Answer,
            secret: String? = "return-secret-1"
        ): Pair<PluginSignIn.Resumption, List<String>> {
            val fake = FakeServer(routes = mapOf("GET /api/v1/plugins/i1/authorization/a1" to answer))
            val resumption = signIn(fake).resume(attempt(returnSecret = secret))
            return resumption to fake.requests.map { it.line }
        }

        fun status(state: String): FakeServer.Answer =
            FakeServer.Answer.Json(200, """{"id":"a1","status":"$state","expires_at":1700000600}""")

        assertEquals(PluginSignIn.Resumption.NotReturned, resumed(status("pending")).first)
        assertEquals(PluginSignIn.Resumption.Waiting, resumed(status("exchanging")).first)
        assertEquals(
            PluginSignIn.Resumption.Finished(PluginSignIn.Outcome.CONNECTED),
            resumed(status("completed")).first
        )
        assertEquals(PluginSignIn.Resumption.Ended, resumed(status("failed")).first)
        assertEquals(
            PluginSignIn.Resumption.Ended,
            resumed(FakeServer.Answer.Json(404, """{"error":"Resource not found"}""")).first
        )
        val unfinishable = resumed(status("returned"), secret = null)
        assertEquals(PluginSignIn.Resumption.Ended, unfinishable.first)
        assertEquals(listOf("GET /api/v1/plugins/i1/authorization/a1"), unfinishable.second)
    }

    @Test
    fun checksBackOffLikeTheWeb() {
        assertEquals(
            listOf(1.0, 1.5, 2.25, 3.38, 5.0, 5.0),
            PluginSignIn.delays.take(6).map { (it * 100).roundToInt() / 100.0 }
        )
    }
}
