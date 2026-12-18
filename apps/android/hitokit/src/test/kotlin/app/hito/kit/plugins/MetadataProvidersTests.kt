package app.hito.kit.plugins

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MetadataProvidersTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun providers(fake: FakeServer): MetadataProviders =
        MetadataProviders(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val settings =
        """{"revision":4,"enabled":true,"providers":[{"kind":"http_plugin","installation_id":"i1"},{"kind":"builtin_musicbrainz"},{"kind":"http_plugin","installation_id":"gone"}],"automatic_artist_lookup":true,"automatic_artwork":true,"automatic_service_search":false}"""

    private val fixture = PluginConnection(
        id = "i1",
        name = "Owned fake",
        capabilities = listOf("catalog", "search"),
        health = PluginConnection.Health.OK,
        revision = 2,
        checkedAt = null
    )
    private val other = PluginConnection(
        id = "i2",
        name = "Other",
        capabilities = listOf("catalog"),
        health = PluginConnection.Health.UNREACHABLE,
        revision = 1,
        checkedAt = null
    )
    private val searchOnly = PluginConnection(
        id = "i3",
        name = "Search only",
        capabilities = listOf("search"),
        health = PluginConnection.Health.OK,
        revision = 1,
        checkedAt = null
    )

    @Test
    fun providersLoadInPriorityOrderWithTheirLabels() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/metadata/settings" to FakeServer.Answer.Json(200, settings)))
        val loaded = providers(fake).load()
        assertTrue(loaded.enabled)
        assertEquals(
            listOf(
                MetadataProviders.Provider.Plugin("i1"),
                MetadataProviders.Provider.MusicBrainz,
                MetadataProviders.Provider.Plugin("gone")
            ),
            loaded.providers
        )
        val connections = listOf(fixture, other, searchOnly)
        assertEquals(
            listOf("Owned fake", "MusicBrainz", "Unavailable saved provider"),
            loaded.providers.map { it.label(connections) }
        )
        assertEquals(
            listOf("Plugin · connected", "Built in", "Plugin · not connected"),
            loaded.providers.map { it.detail(connections) }
        )
        assertEquals(listOf(MetadataProviders.Provider.Plugin("i2")), loaded.available(connections))
        assertTrue(loaded.canAdd)
    }

    @Test
    fun savingSendsTheRevisionStateAndOrder() = runTest {
        val fake = FakeServer(routes = mapOf("PUT /api/v1/metadata/settings" to FakeServer.Answer.Json(200, settings)))
        val preferences = MetadataProviders.Preferences(
            revision = 4,
            enabled = false,
            providers = listOf(MetadataProviders.Provider.MusicBrainz, MetadataProviders.Provider.Plugin("i1"))
        )
        providers(fake).save(preferences)
        val body = fake.requests.first().jsonObject!!
        assertEquals(4, body["revision"]?.jsonPrimitive?.int)
        assertEquals(false, body["enabled"]?.jsonPrimitive?.boolean)
        val sent = body["providers"] as JsonArray
        assertEquals(
            listOf("builtin_musicbrainz", "http_plugin"),
            sent.map { (it as JsonObject)["kind"]?.jsonPrimitive?.content }
        )
        assertEquals("i1", (sent[1] as JsonObject)["installation_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun anOutdatedRevisionIsReported() = runTest {
        val fake = FakeServer(
            routes = mapOf("PUT /api/v1/metadata/settings" to FakeServer.Answer.Json(409, """{"error":"changed"}"""))
        )
        try {
            providers(fake).save(
                MetadataProviders.Preferences(
                    revision = 1,
                    enabled = true,
                    providers = listOf(MetadataProviders.Provider.MusicBrainz)
                )
            )
            fail("Expected Changed")
        } catch (e: MetadataProviders.Problem.Changed) {
            assertEquals(MetadataProviders.Problem.Changed, e)
        }
    }

    @Test
    fun movingKeepsEveryProvider() {
        val preferences = MetadataProviders.Preferences(
            revision = 1,
            enabled = true,
            providers = listOf(
                MetadataProviders.Provider.MusicBrainz,
                MetadataProviders.Provider.Plugin("i1"),
                MetadataProviders.Provider.Plugin("i2")
            )
        )
        preferences.move(MetadataProviders.Provider.Plugin("i2"), byOffset = -1)
        assertEquals(
            listOf(
                MetadataProviders.Provider.MusicBrainz,
                MetadataProviders.Provider.Plugin("i2"),
                MetadataProviders.Provider.Plugin("i1")
            ),
            preferences.providers
        )
        preferences.move(MetadataProviders.Provider.MusicBrainz, byOffset = -1)
        assertEquals(
            listOf(
                MetadataProviders.Provider.MusicBrainz,
                MetadataProviders.Provider.Plugin("i2"),
                MetadataProviders.Provider.Plugin("i1")
            ),
            preferences.providers
        )
    }
}
