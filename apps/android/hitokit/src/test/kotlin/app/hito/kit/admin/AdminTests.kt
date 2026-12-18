package app.hito.kit.admin

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AdminTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun admin(fake: FakeServer): Admin =
        Admin(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun accountsSayWhoTheyAreAndWhenTheyWereActive() = runTest {
        val now = Instant.ofEpochSecond(10_000)
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/users" to FakeServer.Answer.Json(
                    200,
                    """[{"id":"u1","username":"admin","display_name":"Ada","admin":true,"last_active_at":9820,"avatar_version":"p3"},{"id":"u2","username":"guest","display_name":null,"admin":false,"last_active_at":null}]"""
                )
            )
        )
        val accounts = admin(fake).accounts()
        assertEquals(listOf("Ada", "guest"), accounts.map { it.name })
        assertEquals(listOf("p3", null), accounts.map { it.avatarVersion })
        assertEquals(
            listOf("admin · Administrator · active 3 minutes ago", "Member · no open sessions"),
            accounts.map { it.hint(now = now) }
        )
    }

    @Test
    fun activityFromTheLastMinuteOrAheadOfTheClockSaysNow() = runTest {
        val now = Instant.ofEpochSecond(10_000)
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/users" to FakeServer.Answer.Json(
                    200,
                    """[{"id":"u1","username":"admin","display_name":null,"admin":true,"last_active_at":10002},{"id":"u2","username":"guest","display_name":null,"admin":false,"last_active_at":9970}]"""
                )
            )
        )
        val accounts = admin(fake).accounts()
        assertEquals(listOf("Administrator · active now", "Member · active now"), accounts.map { it.hint(now = now) })
    }

    @Test
    fun creatingAnAccountSendsItsCredentials() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/users" to FakeServer.Answer.Json(
                    201,
                    """{"id":"u3","username":"friend","admin":false,"display_name":null}"""
                )
            )
        )
        admin(fake).createAccount(username = " friend ", password = "long enough phrase")
        assertEquals(mapOf("username" to "friend", "password" to "long enough phrase"), fake.requests.first().json)
    }

    @Test
    fun deletingAnAccountConfirmsItsUsername() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/users/u2" to FakeServer.Answer.Text(204, "")))
        admin(fake).deleteAccount("u2", username = "guest")
        assertEquals(mapOf("username" to "guest"), fake.requests.first().json)
    }

    @Test
    fun libraryAccessIsGivenAndRemoved() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "PUT /api/v1/libraries/l1/members/u2" to FakeServer.Answer.Text(204, ""),
                "DELETE /api/v1/libraries/l1/members/u2" to FakeServer.Answer.Text(204, "")
            )
        )
        admin(fake).setAccess(library = "l1", account = "u2", to = true)
        admin(fake).setAccess(library = "l1", account = "u2", to = false)
        assertEquals(
            listOf("PUT /api/v1/libraries/l1/members/u2", "DELETE /api/v1/libraries/l1/members/u2"),
            fake.requests.map { it.line }
        )
    }

    @Test
    fun foldersSayWhetherTheyAreReachable() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/libraries/l1/folders" to FakeServer.Answer.Json(
                    200,
                    """[{"id":"f1","library_id":"l1","host_device":"server","name":"Music folder","revision":2,"connected":true,"available":true,"last_scan_at":100,"latest_job":null},{"id":"f2","library_id":"l1","host_device":"server","name":"Old drive","revision":1,"connected":true,"available":false,"latest_job":{"id":"j1","library_id":"l1","kind":"scan","state":"running","progress":40}}]"""
                )
            )
        )
        val folders = admin(fake).folders("l1")
        assertEquals(listOf("read-only", "can't be reached · scanning 40%"), folders.map { it.status })
        assertEquals(listOf(2, 1), folders.map { it.revision })
    }

    @Test
    fun scanningAndRemovingFolders() = runTest {
        val job = """{"id":"j2","library_id":"l1","kind":"scan","state":"queued","progress":0}"""
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/folders/f1/scan" to FakeServer.Answer.Json(202, job),
                "POST /api/v1/libraries/l1/scan" to FakeServer.Answer.Json(202, "[$job]"),
                "DELETE /api/v1/folders/f1" to FakeServer.Answer.Text(204, "")
            )
        )
        admin(fake).scan(folder = "f1")
        admin(fake).scanAll("l1")
        admin(fake).removeFolder("f1", revision = 2)
        assertEquals(
            listOf("POST /api/v1/folders/f1/scan", "POST /api/v1/libraries/l1/scan", "DELETE /api/v1/folders/f1"),
            fake.requests.map { it.line }
        )
        assertEquals(2, fake.requests.last().jsonObject?.get("revision")?.jsonPrimitive?.int)
    }

    @Test
    fun removingMissingTracksSaysWhatWasKept() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "DELETE /api/v1/libraries/l1/missing-recordings" to FakeServer.Answer.Json(
                    200,
                    """{"removed":3,"kept_referenced":1,"more":false}"""
                )
            )
        )
        assertEquals(
            "Removed 3 tracks. 1 stays because it's in a playlist, liked or downloaded.",
            admin(fake).removeMissing("l1")
        )
        val none = FakeServer(
            routes = mapOf(
                "DELETE /api/v1/libraries/l1/missing-recordings" to FakeServer.Answer.Json(
                    200,
                    """{"removed":0,"kept_referenced":0,"more":false}"""
                )
            )
        )
        assertEquals("No tracks with missing files.", admin(none).removeMissing("l1"))
    }

    @Test
    fun addingAFolderBrowsesTheServersSharedDirectories() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/storage/directories" to FakeServer.Answer.Json(
                    200,
                    """[{"id":"d1","name":"Music","available":true},{"id":"d2","name":"Offline","available":false}]"""
                ),
                "POST /api/v1/storage/browse" to FakeServer.Answer.Json(
                    200,
                    """{"directory":{"directory_id":"d1","components":[]},"directories":[{"name":"Jazz","directory":{"directory_id":"d1","components":["Jazz"]}}],"next_offset":null}"""
                ),
                "POST /api/v1/libraries/l1/folders" to FakeServer.Answer.Json(
                    201,
                    """{"id":"f9","library_id":"l1","host_device":"server","name":"Jazz","revision":1,"connected":true,"available":true}"""
                )
            )
        )
        val roots = admin(fake).sharedDirectories()
        assertEquals(listOf("Music"), roots.map { it.name })
        val inside = admin(fake).browse(roots[0].place)
        assertEquals(listOf("Jazz"), inside.map { it.name })
        admin(fake).addFolder(inside[0].place, to = "l1")
        val body = fake.requests.last().jsonObject!!
        val directory = body["directory"] as JsonObject
        assertEquals("d1", directory["directory_id"]?.jsonPrimitive?.content)
        val components = directory["components"] as JsonArray
        assertEquals(listOf("Jazz"), components.map { it.jsonPrimitive.content })
    }

    @Test
    fun sharedCorrectionsSayWhatTheyChangedAndWhetherTheyApply() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/artist-corrections" to FakeServer.Answer.Json(
                    200,
                    """{"revision":3,"total":2,"offset":0,"limit":25,"items":[{"id":"c1","kind":"split","recordings":1,"retired":0,"applied":true,"revision":2,"promoted_by_me":true},{"id":"c2","kind":"unlink","recordings":4,"retired":2,"applied":false,"revision":5,"promoted_by_me":false}]}"""
                )
            )
        )
        val page = admin(fake).sharedCorrections(offset = 0)
        assertEquals("offset=0&limit=25", fake.requests.first().query)
        assertEquals(2, page.total)
        assertEquals(listOf("Split · 1 recording", "Unlink · 4 recordings"), page.items.map { it.title })
        assertEquals(listOf(null, "2 no longer match the file tags"), page.items.map { it.detail })
        assertEquals(listOf("Applied", "Withdrawn"), page.items.map { it.status })
    }

    @Test
    fun withdrawingASharedCorrectionSendsItsRevisionOnce() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/artist-corrections/c1/undo" to FakeServer.Answer.Json(
                    200,
                    """{"request_id":"7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11","correction_id":"c1","revision":3,"applied":false,"recordings":1}"""
                )
            )
        )
        val request = UUID.fromString("7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11")
        val correction = SharedCorrection(
            id = "c1",
            kind = SharedCorrection.Kind.SPLIT,
            recordings = 1,
            retired = 0,
            applied = true,
            revision = 2
        )
        val note = admin(fake).toggle(correction, request = request)
        val body = fake.requests.first().jsonObject!!
        assertEquals(2, body["expected_revision"]?.jsonPrimitive?.int)
        assertNotNull(body["request_id"])
        assertEquals(request.toString().uppercase(), body["request_id"]?.jsonPrimitive?.content?.uppercase())
        assertEquals("The shared correction was withdrawn.", note)
    }
}
