package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TrackSourcesTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun sources(fake: FakeServer): TrackSources =
        TrackSources(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val choice =
        """{"recording_id":"r1","mode":"manual","revision":3,"sources":[{"selectable":true,"selected":true,"source":{"id":"s1","recording_id":"r1","provider":"local","label":"Fixture 440 Hz.wav","provider_label":null,"ready":true,"can_prepare":false,"match_kind":"verified","device_id":null}},{"selectable":true,"selected":false,"source":{"id":"s2","recording_id":"r1","provider":"youtube","label":"Band / Song","provider_label":"YouTube","ready":false,"can_prepare":true,"match_kind":"best_guess","device_id":null}}]}"""

    @Test
    fun theChoiceListsEachSourceLikeTheWeb() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/source-choice" to FakeServer.Answer.Json(200, choice))
        )
        val loaded = sources(fake).load("r1")
        assertEquals(TrackSources.Mode.MANUAL, loaded.mode)
        assertEquals(3, loaded.revision)
        assertEquals(listOf("Fixture 440 Hz.wav", "YouTube"), loaded.entries.map { it.primary })
        assertEquals(listOf("Music folder", "Band · Song"), loaded.entries.map { it.secondary })
        assertEquals(listOf("Ready", "Not prepared"), loaded.entries.map { it.state })
        assertEquals(listOf(true, false), loaded.entries.map { it.pinned })
        assertEquals(listOf(false, true), loaded.entries.map { it.bestGuess })
        assertEquals(listOf(false, true), loaded.entries.map { it.canPrepare })
        assertEquals("Manual source selection", loaded.modeLabel)
    }

    @Test
    fun choosingASourceSendsItWithAFreshRequest() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/source-choice" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","request_id":"x","revision":4,"source_id":"s2"}"""
                )
            )
        )
        assertEquals(4, sources(fake).choose("r1", source = "s2"))
        val body = fake.requests.first().json!!
        assertEquals("s2", body["source_id"])
        assertTrue(AccountPlaybackStorage.isValidUuid(body["request_id"] ?: ""))
    }

    @Test
    fun returningToAutomaticNamesTheRevisionItSaw() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/source-choice/reset" to FakeServer.Answer.Json(
                    200,
                    """{"recording_id":"r1","request_id":"x","revision":5}"""
                )
            )
        )
        assertEquals(5, sources(fake).reset("r1", revision = 4))
        assertEquals(4, fake.requests.first().jsonObject?.get("expected_revision")?.jsonPrimitive?.int)
    }

    @Test
    fun aChangedChoiceAsksToLookAgain() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/source-choice/reset" to FakeServer.Answer.Json(409, """{"error":"Conflict"}""")
            )
        )
        try {
            sources(fake).reset("r1", revision = 4)
            fail("Expected Changed")
        } catch (_: TrackSources.Problem.Changed) {
        }
    }

    @Test
    fun aTrackWithNoSourcesHasNothingToChoose() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/source-choice" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        val loaded = sources(fake).load("r1")
        assertTrue(loaded.entries.isEmpty())
        assertEquals(TrackSources.Mode.AUTOMATIC, loaded.mode)
    }
}
