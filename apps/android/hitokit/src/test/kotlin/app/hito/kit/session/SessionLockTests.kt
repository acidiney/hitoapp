package app.hito.kit.session

import app.hito.kit.FakeServer
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SessionLockTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    @Test
    fun readsWhetherThisSessionIsLocked() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/account/lock" to FakeServer.Answer.Json(200, """{"pin_enabled":true,"idle_minutes":5,"locked":true}""")
            )
        )
        val status = AccountSession(client = fake.client).lockStatus(at = address, token = "t1")
        assertTrue(status.locked)
        assertEquals("Bearer t1", fake.requests.first().authorization)
    }

    @Test
    fun theRightPinUnlocks() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/unlock" to FakeServer.Answer.Json(200, """{"pin_enabled":true,"idle_minutes":5,"locked":false}""")
            )
        )
        val result = AccountSession(client = fake.client).unlock(at = address, token = "t1", pin = "1234")
        assertEquals(UnlockResult.UNLOCKED, result)
        val request = fake.requests.first()
        assertEquals(mapOf("pin" to "1234"), request.json)
        assertEquals("1", request.header("x-hito-request"))
    }

    @Test
    fun aWrongPinKeepsTheSessionLocked() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/unlock" to FakeServer.Answer.Json(200, """{"pin_enabled":true,"idle_minutes":5,"locked":true}""")
            )
        )
        val result = AccountSession(client = fake.client).unlock(at = address, token = "t1", pin = "0000")
        assertEquals(UnlockResult.WRONG_PIN, result)
    }

    @Test
    fun theServerRefusingAWrongPinIsAWrongPin() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/unlock" to FakeServer.Answer.Json(422, """{"error":"That PIN is not correct. 4 attempts left"}""")
            )
        )
        val result = AccountSession(client = fake.client).unlock(at = address, token = "t1", pin = "0000")
        assertEquals(UnlockResult.WRONG_PIN, result)
    }

    @Test
    fun activityIsReportedSoIdleTimeIsMeasuredFromIt() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/activity" to FakeServer.Answer.Json(200, """{"pin_enabled":true,"idle_minutes":5,"locked":false}""")
            )
        )
        val status = AccountSession(client = fake.client).recordActivity(at = address, token = "t1")
        assertFalse(status.locked)
        val request = fake.requests.first()
        assertEquals("Bearer t1", request.authorization)
        assertEquals("1", request.header("x-hito-request"))
    }

    @Test
    fun tooManyWrongPinsEndTheSession() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/unlock" to FakeServer.Answer.Json(401, """{"error":"Sign in again"}""")
            )
        )
        val result = AccountSession(client = fake.client).unlock(at = address, token = "t1", pin = "0000")
        assertEquals(UnlockResult.SIGNED_OUT, result)
    }

    @Test
    fun aLockedSessionIsNotReportedAsUnreachable() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/me" to FakeServer.Answer.Json(423, """{"error":"Locked"}"""))
        )
        try {
            AccountSession(client = fake.client).currentUser(at = address, token = "t1")
            fail("Expected Locked")
        } catch (e: AccountSession.Problem.Locked) {
            assertEquals(AccountSession.Problem.Locked, e)
        }
    }
}
