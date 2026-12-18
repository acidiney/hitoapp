package app.hito.kit.profile

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProfileTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun api(fake: FakeServer): HitoAPI =
        HitoAPI(address = address, token = "session-token-1", client = fake.client)

    @Test
    fun devicesListTheCurrentOneFirst() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/account/sessions" to FakeServer.Answer.Json(
                    200,
                    """[{"id":"s2","client":"Firefox on Linux","created_at":1,"last_seen_at":20,"current":false},{"id":"s1","client":"Hito for Android","created_at":1,"last_seen_at":10,"current":true}]"""
                )
            )
        )
        val devices = Profile(api(fake)).devices()
        assertEquals(listOf("s1", "s2"), devices.map { it.id })
        assertEquals(listOf("Hito for Android", "Firefox on Linux"), devices.map { it.name })
        assertTrue(devices.first().current)
    }

    @Test
    fun everyRequestNamesTheAndroidApp() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/account/sessions" to FakeServer.Answer.Json(200, "[]")))
        Profile(api(fake)).devices()
        assertTrue(fake.requests.first().header("user-agent")?.startsWith("HitoAndroid/") == true)
    }

    @Test
    fun aDeviceIsSignedOutByItsId() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/account/sessions/s2" to FakeServer.Answer.Text(204, "")))
        Profile(api(fake)).signOut(deviceId = "s2")
        assertEquals(listOf("DELETE /api/v1/account/sessions/s2"), fake.requests.map { it.line })
    }

    @Test
    fun everyOtherDeviceCanBeSignedOutAtOnce() = runTest {
        val fake = FakeServer(
            routes = mapOf("DELETE /api/v1/account/sessions" to FakeServer.Answer.Json(200, """{"revoked":3}"""))
        )
        assertEquals(3, Profile(api(fake)).signOutOthers())
        assertEquals("DELETE /api/v1/account/sessions", fake.requests.first().line)
    }

    @Test
    fun aBlankNameClearsTheDisplayName() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "PUT /api/v1/account/display-name" to FakeServer.Answer.Json(
                    200,
                    """{"id":"u1","username":"tester","display_name":null,"admin":true}"""
                )
            )
        )
        Profile(api(fake)).rename("   ")
        assertTrue(fake.requests.first().jsonObject?.get("display_name") is JsonNull)
    }

    @Test
    fun aPhotoIsSentAsItsBytesAndComesBackVersioned() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "PUT /api/v1/account/avatar" to FakeServer.Answer.Json(
                    200,
                    """{"id":"u1","username":"tester","display_name":null,"admin":true,"avatar_version":"v7"}"""
                )
            )
        )
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val user = Profile(api(fake)).setPhoto(bytes)
        assertEquals("v7", user.avatarVersion)
        assertArrayEquals(bytes, fake.requests.first().body)
        assertEquals("application/octet-stream", fake.requests.first().header("content-type"))
        assertEquals("1", fake.requests.first().header("x-hito-request"))
        assertEquals(listOf("api", "v1", "accounts", "u1", "avatar"), Profile.photoPath(account = user.id))
    }

    @Test
    fun aPhotoThatIsTooBigOrNotAPictureSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf("PUT /api/v1/account/avatar" to FakeServer.Answer.Json(413, """{"error":"too large"}"""))
        )
        try {
            Profile(api(fake)).setPhoto(byteArrayOf(1))
            fail("Expected TooBig")
        } catch (e: Profile.PhotoProblem.TooBig) {
            assertEquals(Profile.PhotoProblem.TooBig, e)
        }
        val other = FakeServer(
            routes = mapOf("PUT /api/v1/account/avatar" to FakeServer.Answer.Json(422, """{"error":"unsupported"}"""))
        )
        try {
            Profile(api(other)).setPhoto(byteArrayOf(1))
            fail("Expected NotAPicture")
        } catch (e: Profile.PhotoProblem.NotAPicture) {
            assertEquals(Profile.PhotoProblem.NotAPicture, e)
        }
        assertEquals("That photo is over 2 MB. Choose a smaller one.", Profile.PhotoProblem.TooBig.errorMessage)
    }

    @Test
    fun removingThePhotoClearsItsVersion() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "DELETE /api/v1/account/avatar" to FakeServer.Answer.Json(
                    200,
                    """{"id":"u1","username":"tester","display_name":null,"admin":true,"avatar_version":null}"""
                )
            )
        )
        val user = Profile(api(fake)).removePhoto()
        assertNull(user.avatarVersion)
    }

    @Test
    fun theSourceOrderMovesAndSavesWithItsRevision() = runTest {
        val orderJson =
            """{"revision":4,"fallback":true,"entries":[{"kind":"local_files"},{"kind":"saved_copies"},{"kind":"provider","installation_id":"i1"}]}"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/source-preferences" to FakeServer.Answer.Json(200, orderJson),
                "PUT /api/v1/source-preferences" to FakeServer.Answer.Json(200, orderJson)
            )
        )
        val current = SourceOrder(api(fake)).load()
        assertEquals(
            listOf(
                SourceOrder.Entry.LocalFiles,
                SourceOrder.Entry.SavedCopies,
                SourceOrder.Entry.Provider("i1")
            ),
            current.entries
        )
        current.move(2, byOffset = -1)
        SourceOrder(api(fake)).save(current)
        val body = fake.requests.last().jsonObject!!
        assertEquals(4, body["revision"]?.jsonPrimitive?.int)
        val entries = body["entries"] as JsonArray
        assertEquals(
            listOf("local_files", "provider", "saved_copies"),
            entries.map { (it as JsonObject)["kind"]?.jsonPrimitive?.content ?: "" }
        )
    }

    @Test
    fun aNewPasswordIsCheckedBeforeItIsSent() {
        assertEquals("Use a new password of at least 12 characters.", PasswordChange.problem(new = "short", again = "short"))
        assertEquals(
            "The new passwords don't match.",
            PasswordChange.problem(new = "long enough phrase", again = "long enough phrasf")
        )
        assertNull(PasswordChange.problem(new = "long enough phrase", again = "long enough phrase"))
    }

    @Test
    fun changingThePasswordSaysHowManyOtherDevicesWereSignedOut() = runTest {
        val fake = FakeServer(
            routes = mapOf("POST /api/v1/account/password" to FakeServer.Answer.Json(200, """{"revoked":2}"""))
        )
        val done = Profile(api(fake)).changePassword(current = "old secret phrase", new = "new secret phrase")
        assertEquals("Password changed. 2 other devices were signed out.", done)
        assertEquals(
            mapOf("current_password" to "old secret phrase", "new_password" to "new secret phrase"),
            fake.requests.first().json
        )
        val alone = FakeServer(
            routes = mapOf("POST /api/v1/account/password" to FakeServer.Answer.Json(200, """{"revoked":0}"""))
        )
        assertEquals("Password changed.", Profile(api(alone)).changePassword(current = "a", new = "b"))
    }

    @Test
    fun aWrongCurrentPasswordSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/password" to FakeServer.Answer.Json(
                    422,
                    """{"code":"wrong_password","message":"Wrong password"}"""
                )
            )
        )
        try {
            Profile(api(fake)).changePassword(current = "bad", new = "new secret phrase")
            fail("Expected WrongPassword")
        } catch (e: PasswordChange.Problem.WrongPassword) {
            assertEquals(PasswordChange.Problem.WrongPassword, e)
        }
    }

    @Test
    fun deletingTheCurrentAccountSendsUsernameAndPasswordAndAcceptsOnlyNoContent() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/account" to FakeServer.Answer.Text(204, "")))
        Profile(api(fake)).deleteAccount(username = "tester", currentPassword = "current secret")
        assertEquals(listOf("DELETE /api/v1/account"), fake.requests.map { it.line })
        assertEquals(
            mapOf("username" to "tester", "current_password" to "current secret"),
            fake.requests.first().json
        )
    }

    @Test
    fun deletingTheCurrentAccountExplainsLastAdministratorAndUnsupportedServers() = runTest {
        val conflict = FakeServer(
            routes = mapOf("DELETE /api/v1/account" to FakeServer.Answer.Json(409, """{"code":"conflict","message":"Conflict"}"""))
        )
        try {
            Profile(api(conflict)).deleteAccount(username = "admin", currentPassword = "secret")
            fail("Expected Conflict")
        } catch (e: Profile.DeleteAccountProblem.Conflict) {
            assertEquals(Profile.DeleteAccountProblem.Conflict, e)
        }
        val oldServer = FakeServer(
            routes = mapOf("DELETE /api/v1/account" to FakeServer.Answer.Json(404, """{"error":"not found"}"""))
        )
        try {
            Profile(api(oldServer)).deleteAccount(username = "tester", currentPassword = "secret")
            fail("Expected Unsupported")
        } catch (e: Profile.DeleteAccountProblem.Unsupported) {
            assertEquals(Profile.DeleteAccountProblem.Unsupported, e)
        }
        val method = FakeServer(
            routes = mapOf("DELETE /api/v1/account" to FakeServer.Answer.Json(405, """{"error":"method not allowed"}"""))
        )
        try {
            Profile(api(method)).deleteAccount(username = "tester", currentPassword = "secret")
            fail("Expected Unsupported")
        } catch (e: Profile.DeleteAccountProblem.Unsupported) {
            assertEquals(Profile.DeleteAccountProblem.Unsupported, e)
        }
    }

    @Test
    fun deletingTheCurrentAccountRequiresA204Response() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/account" to FakeServer.Answer.Json(200, """{}""")))
        try {
            Profile(api(fake)).deleteAccount(username = "tester", currentPassword = "secret")
            fail("Expected Unexpected(200)")
        } catch (e: HitoAPI.Problem.Unexpected) {
            assertEquals(200, e.status)
        }
    }

    @Test
    fun deletingTheCurrentAccountExplainsCredentialAndLockFailures() = runTest {
        val wrongPassword = FakeServer(
            routes = mapOf(
                "DELETE /api/v1/account" to FakeServer.Answer.Json(422, """{"code":"wrong_password","message":"Wrong password"}""")
            )
        )
        try {
            Profile(api(wrongPassword)).deleteAccount(username = "tester", currentPassword = "bad")
            fail("Expected WrongPassword")
        } catch (e: Profile.DeleteAccountProblem.WrongPassword) {
            assertEquals(Profile.DeleteAccountProblem.WrongPassword, e)
        }
        val locked = FakeServer(
            routes = mapOf(
                "DELETE /api/v1/account" to FakeServer.Answer.Json(429, """{"code":"too_many_tries","message":"Try later"}""")
            )
        )
        try {
            Profile(api(locked)).deleteAccount(username = "tester", currentPassword = "secret")
            fail("Expected TooManyTries")
        } catch (e: Profile.DeleteAccountProblem.TooManyTries) {
            assertEquals(Profile.DeleteAccountProblem.TooManyTries, e)
        }
        val lock = FakeServer(
            routes = mapOf("DELETE /api/v1/account" to FakeServer.Answer.Json(423, """{"error":"locked"}"""))
        )
        try {
            Profile(api(lock)).deleteAccount(username = "tester", currentPassword = "secret")
            fail("Expected Locked")
        } catch (e: Profile.DeleteAccountProblem.Locked) {
            assertEquals(Profile.DeleteAccountProblem.Locked, e)
        }
    }
}
