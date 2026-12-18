package app.hito.kit.plugins

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginsTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val settings =
        """{"credential_storage_ready":true,"installations":[{"id":"i1","service_id":"s1","revision":1,"checked_at":1,"credential_set":false,"health":{"state":"ok"},"manifest":{"id":"yt","name":"YouTube","protocol_version":1,"capabilities":["search","sources","metadata"]}},{"id":"i2","service_id":"s2","revision":1,"checked_at":1,"credential_set":false,"health":{"state":"unreachable","reason":"network"},"manifest":{"id":"sp","name":"Spotify public playlists","protocol_version":1,"capabilities":["playlists","artwork"]}}],"services":[{"id":"s1","name":"YouTube","base_url":"http://yt","revision":1},{"id":"s2","name":"Spotify public playlists","base_url":"http://sp","revision":1},{"id":"s3","name":"Lyrics","base_url":"http://ly","revision":1}]}"""

    private fun plugins(fake: FakeServer): Plugins =
        Plugins(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun connectionsListTheirCapabilitiesInTheDesignsWords() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, settings)))
        val state = plugins(fake).load()
        assertEquals(listOf("YouTube", "Spotify public playlists"), state.connections.map { it.name })
        assertEquals(
            listOf("Search · Playback · Track details", "Playlists · Covers"),
            state.connections.map { it.summary }
        )
        assertEquals(
            listOf(PluginConnection.Health.OK, PluginConnection.Health.UNREACHABLE),
            state.connections.map { it.health }
        )
    }

    @Test
    fun unhealthyConnectionsSayWhatIsWrongLikeTheWeb() {
        fun connection(health: PluginConnection.Health, reason: String?): PluginConnection =
            PluginConnection(
                id = "i1",
                name = "YouTube",
                capabilities = emptyList(),
                health = health,
                revision = 1,
                checkedAt = null,
                healthReason = reason
            )

        assertNull(connection(PluginConnection.Health.OK, null).notice)
        assertEquals(
            PluginConnection.Notice(
                title = "YouTube is not responding right now.",
                hint = "Try again in a moment."
            ),
            connection(PluginConnection.Health.UNREACHABLE, "network").notice
        )
        assertEquals(
            PluginConnection.Notice(
                title = "Hito cannot reach YouTube.",
                hint = "Check the server's internet connection or DNS."
            ),
            connection(PluginConnection.Health.DEGRADED, "network").notice
        )
        assertEquals(
            PluginConnection.Notice(
                title = "YouTube is refusing requests right now.",
                hint = "Try again later."
            ),
            connection(PluginConnection.Health.DEGRADED, "refused").notice
        )
        assertEquals(
            PluginConnection.Notice(
                title = "YouTube needs its credentials updated.",
                hint = "Open the plugin and sign in again."
            ),
            connection(PluginConnection.Health.CREDENTIALS_REQUIRED, null).notice
        )
    }

    @Test
    fun aServiceThatSignsInButHasNoCredentialNeedsSignIn() = runTest {
        val signing =
            """{"credential_storage_ready":true,"installations":[{"id":"i3","service_id":"s3","revision":1,"checked_at":1,"credential_set":false,"health":{"state":"degraded","reason":"refused"},"manifest":{"id":"sp","name":"Spotify","protocol_version":1,"capabilities":["playlists"],"authorization":{"kind":"oauth2_pkce","client_id":"c","authorization_endpoint":"https://a","token_endpoint":"https://t","scopes":["read"]}}}],"services":[]}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, signing)))
        val connection = plugins(fake).load().connections.first()
        assertTrue(connection.needsSignIn)
        assertEquals("refused", connection.healthReason)
    }

    @Test
    fun whatPluginsPowerNamesTheProviderForEachCapability() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, settings)))
        val state = plugins(fake).load()
        assertEquals(
            listOf("Search", "Playback", "Track details", "Playlists", "Covers", "Lyrics"),
            state.powers.map { it.name }
        )
        assertEquals(
            listOf(
                listOf("YouTube"),
                listOf("YouTube"),
                listOf("YouTube"),
                listOf("Spotify public playlists"),
                listOf("Spotify public playlists"),
                emptyList()
            ),
            state.powers.map { it.providers }
        )
    }

    @Test
    fun servicesNotYetConnectedAreAvailable() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, settings)))
        val state = plugins(fake).load()
        assertEquals(listOf("Lyrics"), state.available.map { it.name })
    }

    @Test
    fun checkingAConnectionKeepsTheCredentialAndReportsAnUpdate() = runTest {
        val installation =
            """{"id":"i1","service_id":"s1","revision":2,"checked_at":5,"credential_set":false,"health":{"state":"ok"},"manifest":{"id":"yt","name":"YouTube","protocol_version":1,"capabilities":["search"]}}"""
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/refresh" to FakeServer.Answer.Json(
                    200,
                    """{"kind":"updated","installation":$installation}"""
                )
            )
        )
        val result = plugins(fake).check("i1", revision = 1)
        assertEquals(
            Plugins.CheckResult.Updated(
                PluginConnection(
                    id = "i1",
                    name = "YouTube",
                    capabilities = listOf("search"),
                    health = PluginConnection.Health.OK,
                    revision = 2,
                    checkedAt = Instant.ofEpochSecond(5)
                )
            ),
            result
        )
        val body = fake.requests.first().jsonObject!!
        assertEquals(1, body["revision"]?.jsonPrimitive?.int)
        val credential = body["credential"] as JsonObject
        assertEquals("keep", credential["action"]?.jsonPrimitive?.content)
        assertTrue(body["accept_manifest_digest"] is JsonNull)
    }

    @Test
    fun aPluginAskingForMoreNamesWhatItWants() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/refresh" to FakeServer.Answer.Json(
                    200,
                    """{"kind":"review_required","digest":"d1","manifest":{"id":"yt","name":"YouTube","protocol_version":1,"capabilities":["search","artwork"]}}"""
                )
            )
        )
        val result = plugins(fake).check("i1", revision = 1, had = listOf("search"))
        assertEquals(Plugins.CheckResult.Review(digest = "d1", wants = listOf("Covers")), result)
    }

    @Test
    fun aPluginAskingToSignInNamesIt() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/refresh" to FakeServer.Answer.Json(
                    200,
                    """{"kind":"review_required","digest":"d2","manifest":{"id":"yt","name":"YouTube","protocol_version":1,"capabilities":["search"],"authorization":{"kind":"oauth2_pkce","client_id":"c","authorization_endpoint":"https://a","token_endpoint":"https://t","scopes":["read"]}}}"""
                )
            )
        )
        assertEquals(
            Plugins.CheckResult.Review(digest = "d2", wants = listOf("Account sign-in")),
            plugins(fake).check("i1", revision = 1, had = listOf("search"))
        )
        assertEquals(
            Plugins.CheckResult.Review(digest = "d2", wants = emptyList()),
            plugins(fake).check("i1", revision = 1, had = listOf("search"), signsIn = true)
        )
    }

    @Test
    fun acceptingAReviewSendsItsDigest() = runTest {
        val installation =
            """{"id":"i1","service_id":"s1","revision":3,"checked_at":5,"credential_set":false,"health":null,"manifest":{"id":"yt","name":"YouTube","protocol_version":1,"capabilities":["search","artwork"]}}"""
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/refresh" to FakeServer.Answer.Json(
                    200,
                    """{"kind":"updated","installation":$installation}"""
                )
            )
        )
        plugins(fake).check("i1", revision = 2, accept = "d1")
        assertEquals("d1", fake.requests.first().jsonObject?.get("accept_manifest_digest")?.jsonPrimitive?.content)
    }

    @Test
    fun removingAPluginDeletesItsInstallation() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/plugins/i1" to FakeServer.Answer.Text(204, "")))
        plugins(fake).remove("i1", revision = 3)
        assertEquals(listOf("DELETE /api/v1/plugins/i1"), fake.requests.map { it.line })
        assertEquals("application/json", fake.requests.first().header("content-type"))
        assertEquals(3, fake.requests.first().jsonObject?.get("revision")?.jsonPrimitive?.int)
    }

    @Test
    fun aPluginIsSearchedWithItsRevision() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/i1/search" to FakeServer.Answer.Json(
                    200,
                    """{"items":[{"id":"p1","title":"Remote Song","artist":"Remote Band","duration_ms":200000}],"next_cursor":null}"""
                )
            )
        )
        val found = plugins(fake).search("i1", revision = 2, query = "remote")
        assertEquals(
            listOf(PluginResult(id = "p1", title = "Remote Song", artist = "Remote Band", durationMs = 200000)),
            found
        )
        val body = fake.requests.first().jsonObject!!
        assertEquals(2, body["installation_revision"]?.jsonPrimitive?.int)
        assertEquals("remote", body["query"]?.jsonPrimitive?.content)
        assertEquals(10, body["limit"]?.jsonPrimitive?.int)
    }

    @Test
    fun addingAResultAdoptsItIntoTheLibrary() = runTest {
        val recording =
            """{"id":"r9","library_id":"l1","title":"Remote Song","inherited_title":"Remote Song","inherited_artist":"Remote Band","artist":"Remote Band","duration_ms":200000,"available":false,"plays_from_services":true,"liked":false,"album":null,"release_id":null}"""
        val fake = FakeServer(routes = mapOf("POST /api/v1/plugins/i1/recordings" to FakeServer.Answer.Json(200, recording)))
        val track = plugins(fake).adopt("i1", revision = 2, result = "p1")
        assertEquals("r9", track.id)
        assertTrue(track.playsFromServices)
        assertEquals("p1", fake.requests.first().jsonObject?.get("provider_recording_id")?.jsonPrimitive?.content)
    }

    @Test
    fun aPluginThatSignsInToAnAccountSaysSo() = runTest {
        val signing =
            """{"credential_storage_ready":true,"installations":[{"id":"i3","service_id":"s3","revision":1,"checked_at":1,"credential_set":false,"health":{"state":"ok"},"manifest":{"id":"sp","name":"Spotify","protocol_version":1,"capabilities":["playlists"],"authorization":{"kind":"oauth2_pkce","client_id":"c","authorization_endpoint":"https://a","token_endpoint":"https://t","scopes":["read"]}}}],"services":[]}"""
        val fake = FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, signing)))
        val state = plugins(fake).load()
        assertEquals(listOf(true), state.connections.map { it.signsIn })
        val plain = plugins(FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, settings)))).load()
        assertEquals(listOf(false, false), plain.connections.map { it.signsIn })
    }

    @Test
    fun accountSignInReadsTheConnectionState() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/plugins/i3/connection" to FakeServer.Answer.Json(
                    200,
                    """{"status":"needs_reauthorization","scopes":["read"],"expires_at":null}"""
                )
            )
        )
        assertEquals(PluginAccount.NEEDS_SIGN_IN_AGAIN, plugins(fake).account("i3"))
        val connected = FakeServer(
            routes = mapOf(
                "GET /api/v1/plugins/i3/connection" to FakeServer.Answer.Json(
                    200,
                    """{"status":"connected","scopes":["read"],"expires_at":9}"""
                )
            )
        )
        assertEquals(PluginAccount.CONNECTED, plugins(connected).account("i3"))
        val none = FakeServer(
            routes = mapOf(
                "GET /api/v1/plugins/i3/connection" to FakeServer.Answer.Json(
                    200,
                    """{"status":"not_connected","scopes":[]}"""
                )
            )
        )
        assertEquals(PluginAccount.NOT_CONNECTED, plugins(none).account("i3"))
    }

    @Test
    fun signingOutOfTheAccountKeepsThePlugin() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/plugins/i3/connection" to FakeServer.Answer.Text(204, "")))
        plugins(fake).signOut("i3")
        assertEquals(listOf("DELETE /api/v1/plugins/i3/connection"), fake.requests.map { it.line })
    }

    @Test
    fun anOfferKeepsItsServiceRevision() = runTest {
        val fake = FakeServer(routes = mapOf("GET /api/v1/plugins" to FakeServer.Answer.Json(200, settings)))
        val state = plugins(fake).load()
        assertEquals(listOf(PluginOffer(id = "s3", name = "Lyrics", revision = 1)), state.available)
    }

    @Test
    fun everyCapabilityAPluginAsksForIsNamedBeforeYouAccept() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/preview" to FakeServer.Answer.Json(
                    200,
                    """{"digest":"d9","manifest":{"id":"lk","name":"Linker","protocol_version":1,"capabilities":["source_links","catalog","source_preparation","sources","future_power"]}}"""
                )
            )
        )
        val preview = plugins(fake).preview(PluginOffer(id = "s3", name = "Linker", revision = 4), token = "")
        assertEquals(
            listOf("Playback", "Links", "Browse", "Faster playback", "Future power"),
            preview.turnsOn
        )
    }

    @Test
    fun connectingStartsWithAPreviewOfWhatItTurnsOn() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/plugins/preview" to FakeServer.Answer.Json(
                    200,
                    """{"digest":"d9","manifest":{"id":"ly","name":"Lyrics","protocol_version":1,"capabilities":["lyrics","search"]}}"""
                )
            )
        )
        val preview = plugins(fake).preview(PluginOffer(id = "s3", name = "Lyrics", revision = 4), token = "")
        assertEquals(
            PluginPreview(digest = "d9", name = "Lyrics", turnsOn = listOf("Search", "Lyrics"), signsIn = false),
            preview
        )
        val body = fake.requests.first().jsonObject!!
        assertEquals("s3", body["service_id"]?.jsonPrimitive?.content)
        assertEquals(4, body["service_revision"]?.jsonPrimitive?.int)
        assertTrue(body["bearer_token"] is JsonNull)
    }

    @Test
    fun acceptingAPreviewConnectsWithItsDigestAndToken() = runTest {
        val installation =
            """{"id":"i9","service_id":"s3","revision":1,"checked_at":5,"credential_set":true,"health":{"state":"ok"},"manifest":{"id":"ly","name":"Lyrics","protocol_version":1,"capabilities":["lyrics"]}}"""
        val fake = FakeServer(routes = mapOf("POST /api/v1/plugins" to FakeServer.Answer.Json(201, installation)))
        val connection = plugins(fake).connect(PluginOffer(id = "s3", name = "Lyrics", revision = 4), token = " key-1 ", digest = "d9")
        assertEquals("i9", connection.id)
        val body = fake.requests.first().jsonObject!!
        assertEquals("d9", body["accept_manifest_digest"]?.jsonPrimitive?.content)
        assertEquals("key-1", body["bearer_token"]?.jsonPrimitive?.content)
    }
}
