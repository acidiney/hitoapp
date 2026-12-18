package app.hito.kit.profile

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val lookups =
        """{"revision":3,"enabled":true,"providers":[],"automatic_artist_lookup":true,"automatic_artwork":false,"automatic_service_search":true}"""

    private fun privacy(fake: FakeServer): Privacy =
        Privacy(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun privacySettingsLoadTogether() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/account/lock" to FakeServer.Answer.Json(
                    200,
                    """{"pin_enabled":true,"idle_minutes":15,"locked":false}"""
                ),
                "GET /api/v1/history/preferences" to FakeServer.Answer.Json(200, """{"enabled":false}"""),
                "GET /api/v1/metadata/settings" to FakeServer.Answer.Json(200, lookups)
            )
        )
        val settings = privacy(fake).load()
        assertEquals(
            PrivacySettings(
                pinEnabled = true,
                idleMinutes = 15,
                history = false,
                artistLookup = true,
                artwork = false,
                automaticServiceSearch = true
            ),
            settings
        )
    }

    @Test
    fun lockingNowAsksTheServerToLock() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/lock" to FakeServer.Answer.Json(
                    200,
                    """{"pin_enabled":true,"idle_minutes":15,"locked":true}"""
                )
            )
        )
        assertTrue(privacy(fake).lockNow())
        assertEquals("1", fake.requests.first().header("x-hito-request"))
    }

    @Test
    fun historyCanBeTurnedOffAndDeleted() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "PUT /api/v1/history/preferences" to FakeServer.Answer.Json(200, """{"enabled":false}"""),
                "DELETE /api/v1/history" to FakeServer.Answer.Json(200, """{"removed":4}""")
            )
        )
        assertFalse(privacy(fake).saveHistory(false))
        privacy(fake).deleteHistory()
        assertEquals(false, fake.requests.first().jsonObject?.get("enabled")?.jsonPrimitive?.boolean)
        assertEquals(listOf("PUT /api/v1/history/preferences", "DELETE /api/v1/history"), fake.requests.map { it.line })
        assertTrue(fake.requests.all { it.header("x-hito-request") == "1" })
    }

    @Test
    fun eachAutomaticLookupIsSavedOnItsOwn() = runTest {
        val fake = FakeServer(routes = mapOf("PUT /api/v1/metadata/automation" to FakeServer.Answer.Json(200, lookups)))
        val saved = privacy(fake).saveLookup(Privacy.Lookup.ARTWORK, false)
        assertEquals(listOf("automatic_artwork"), fake.requests.first().jsonObject?.keys?.sorted())
        assertEquals(false, fake.requests.first().jsonObject?.get("automatic_artwork")?.jsonPrimitive?.boolean)
        assertFalse(saved.artwork)
        assertTrue(saved.artistLookup)
    }

    @Test
    fun serviceSearchPreferenceIsLoadedAndSavedIndependently() = runTest {
        val updated =
            """{"revision":4,"enabled":true,"providers":[],"automatic_artist_lookup":true,"automatic_artwork":false,"automatic_service_search":false}"""
        val fake = FakeServer(routes = mapOf("PUT /api/v1/metadata/automation" to FakeServer.Answer.Json(200, updated)))
        val saved = privacy(fake).saveLookup(Privacy.Lookup.SERVICE_SEARCH, false)
        assertEquals(listOf("automatic_service_search"), fake.requests.first().jsonObject?.keys?.sorted())
        assertEquals(false, fake.requests.first().jsonObject?.get("automatic_service_search")?.jsonPrimitive?.boolean)
        assertEquals(false, saved.automaticServiceSearch)
    }

    @Test
    fun oldServersWithoutServiceSearchPreferenceKeepItUnavailable() = runTest {
        val oldLookups =
            """{"revision":3,"enabled":true,"providers":[],"automatic_artist_lookup":true,"automatic_artwork":false}"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/account/lock" to FakeServer.Answer.Json(
                    200,
                    """{"pin_enabled":false,"idle_minutes":0,"locked":false}"""
                ),
                "GET /api/v1/history/preferences" to FakeServer.Answer.Json(200, """{"enabled":true}"""),
                "GET /api/v1/metadata/settings" to FakeServer.Answer.Json(200, oldLookups)
            )
        )
        val settings = privacy(fake).load()
        assertNull(settings.automaticServiceSearch)
    }

    @Test
    fun changingTheLockNeedsThePasswordAndKeepsThePinWhenNoneIsGiven() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "PUT /api/v1/account/pin" to FakeServer.Answer.Json(
                    200,
                    """{"pin_enabled":true,"idle_minutes":60,"locked":false}"""
                )
            )
        )
        val lock = privacy(fake).saveLock(pin = null, idleMinutes = 60, password = "test-password")
        assertEquals(60, lock.idleMinutes)
        assertTrue(lock.pinEnabled)
        val body = fake.requests.first().jsonObject!!
        assertEquals(60, body["idle_minutes"]?.jsonPrimitive?.int)
        assertEquals("test-password", body["password"]?.jsonPrimitive?.content)
        assertTrue(body["pin"] is JsonNull)
    }

    @Test
    fun removingThePinNeedsThePassword() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/account/pin/remove" to FakeServer.Answer.Json(
                    200,
                    """{"pin_enabled":false,"idle_minutes":15,"locked":false}"""
                )
            )
        )
        val lock = privacy(fake).removePin(password = "test-password")
        assertFalse(lock.pinEnabled)
        val body = fake.requests.first().jsonObject!!
        assertEquals("test-password", body["password"]?.jsonPrimitive?.content)
    }
}
