package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddress
import app.hito.kit.connection.ServerAddressInput
import java.util.UUID
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlaybackTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val sources =
        """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true,"match_kind":"best_guess"},{"id":"s1","recording_id":"r1","provider":"local","label":"Local file","ready":true,"can_prepare":false,"match_kind":"verified"},{"id":"s2","recording_id":"r1","provider":"youtube","label":"YouTube","provider_label":"YouTube","ready":true,"can_prepare":false,"match_kind":"best_guess"}]"""
    private val lease = """{"id":"6f0b7c1e-0000-4000-8000-000000000001","expires_at":1900000000}"""

    private fun playback(fake: FakeServer): Playback =
        Playback(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun theFirstReadySourceInTheListenersOrderIsLeased() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease)
            )
        )
        val audio = playback(fake).prepare("r1")
        assertEquals("s1", audio.sourceId)
        assertEquals("Local file", audio.sourceLabel)
        assertEquals(
            "http://192.168.1.20:8080/api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001/audio",
            audio.url.toString()
        )
        assertEquals(mapOf("Authorization" to "Bearer session-token-1"), audio.headers)
        val begin = fake.requests.last()
        assertEquals("1", begin.header("x-hito-request"))
        assertEquals(mapOf("recording_id" to "r1", "source_id" to "s1"), begin.json)
    }

    @Test
    fun aTaggedPlayerNamesItsRunAndEachLeaseRequest() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease)
            )
        )
        val tagged = Playback(
            api = HitoAPI(address = address, token = "session-token-1", client = fake.client),
            client = "android-run-2"
        )
        tagged.prepare("r1")
        val begin = fake.requests.last().json!!
        assertEquals("android-run-2", begin["client"])
        assertTrue(AccountPlaybackStorage.isValidUuid(begin["request_id"] ?: ""))
    }

    @Test
    fun aLostAnswerIsAskedAgainWithTheSameRequestOnce() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources)),
            failures = mapOf("http://192.168.1.20:8080/api/v1/playback/leases" to FakeServer.Failure.NETWORK_CONNECTION_LOST)
        )
        val tagged = Playback(
            api = HitoAPI(address = address, token = "session-token-1", client = fake.client),
            client = "android-run-2"
        )
        try {
            tagged.prepare("r1")
            fail("Expected failure")
        } catch (_: Exception) {
        }
        val begins = fake.requests
            .filter { it.line == "POST http://192.168.1.20:8080/api/v1/playback/leases" }
            .mapNotNull { it.json?.get("request_id") }
        assertEquals(2, begins.size)
        assertEquals(1, begins.toSet().size)
    }

    @Test
    fun theLeasesAnEarlierRunLeftAreReturnedByItsTag() = runTest {
        val fake = FakeServer(routes = mapOf("DELETE /api/v1/playback/leases" to FakeServer.Answer.Text(204, "")))
        playback(fake).releaseLeft(byClient = "android-run-1")
        val release = fake.requests.last()
        assertEquals("DELETE /api/v1/playback/leases", release.line)
        assertEquals("client=android-run-1", release.query)
        assertEquals("1", release.header("x-hito-request"))
    }

    @Test
    fun aServerThatDoesNotNameTheMatchKindStillPlays() = runTest {
        val older = """[{"id":"s1","recording_id":"r1","label":"Local file","ready":true,"can_prepare":false}]"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, older),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease)
            )
        )
        assertEquals("s1", playback(fake).prepare("r1").sourceId)
        assertEquals(listOf("Local file"), playback(fake).sources("r1").map { it.label })
    }

    @Test
    fun aLeaseIsReleasedWhenTheTrackIsDone() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease),
                "DELETE /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001" to FakeServer.Answer.Text(204, "")
            )
        )
        val audio = playback(fake).prepare("r1")
        assertEquals("6f0b7c1e-0000-4000-8000-000000000001", audio.leaseId)
        playback(fake).release(audio.leaseId)
        val release = fake.requests.last()
        assertEquals("DELETE /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001", release.line)
        assertEquals("1", release.header("x-hito-request"))
    }

    @Test
    fun afterASourceFailsTheNextReadyOneIsTried() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease)
            )
        )
        val audio = playback(fake).prepare("r1", skipping = setOf("s1"))
        assertEquals("s2", audio.sourceId)
        assertEquals("YouTube", audio.sourceLabel)
    }

    @Test
    fun aTrackWithNoReadySourceSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources))
        )
        try {
            playback(fake).prepare("r1", skipping = setOf("s1", "s2"))
            fail("Expected NoReadySource")
        } catch (_: Playback.Problem.NoReadySource) {
        }
        assertFalse(fake.requests.any { it.line == "POST /api/v1/playback/leases" })
    }

    @Test
    fun aRefusedLeaseMovesOnToTheNextSource() = runTest {
        for (status in listOf(404, 409)) {
            val fake = FakeServer(
                routes = mapOf(
                    "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                    "POST /api/v1/playback/leases" to FakeServer.Answer.Json(status, """{"error":"Source is not available"}""")
                )
            )
            try {
                playback(fake).prepare("r1")
                fail("Expected NoReadySource")
            } catch (_: Playback.Problem.NoReadySource) {
            }
            val tried = fake.requests
                .filter { it.line == "POST /api/v1/playback/leases" }
                .mapNotNull { it.json?.get("source_id") }
            assertEquals(listOf("s1", "s2"), tried)
        }
    }

    @Test
    fun disabledFallbackStopsAfterTheFirstRefusedReadySource() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(404, """{"error":"Source is not available"}""")
            )
        )
        try {
            playback(fake).acquire("r1", allowingSourceFallback = false)
            fail("Expected NoReadySource")
        } catch (_: Playback.Problem.NoReadySource) {
        }
        val tried = fake.requests
            .filter { it.line == "POST /api/v1/playback/leases" }
            .mapNotNull { it.json?.get("source_id") }
        assertEquals(listOf("s1"), tried)
        assertFalse(fake.requests.any { it.line == "POST /api/v1/recordings/r1/sources/resolve" })
    }

    @Test
    fun failedLeaseAttemptsCountAgainstTheSixSourceLimit() = runTest {
        val manySources = (0 until 8).joinToString(",") { index ->
            """{"id":"s$index","recording_id":"r1","provider":"service","label":"Service","ready":true,"can_prepare":false}"""
        }
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, "[$manySources]"),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(502, """{"error":"Temporarily unavailable"}""")
            )
        )
        try {
            playback(fake).prepare("r1")
            fail("Expected Unexpected(502)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(502, error.status)
        }
        assertEquals(
            SourceFallback.ATTEMPTS,
            fake.requests.count { it.line == "POST /api/v1/playback/leases" }
        )
    }

    @Test
    fun inconclusiveLeaseFailuresPropagateInsteadOfBecomingNoSource() = runTest {
        suspend fun failure(answer: FakeServer.Answer): HitoAPI.Problem? {
            val fake = FakeServer(
                routes = mapOf(
                    "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                    "POST /api/v1/playback/leases" to answer
                )
            )
            return try {
                playback(fake).acquire("r1")
                null
            } catch (error: HitoAPI.Problem) {
                error
            }
        }

        assertEquals(HitoAPI.Problem.Refused(429), failure(FakeServer.Answer.Json(429, """{"error":"Too many requests"}""")))
        assertEquals(HitoAPI.Problem.Refused(403), failure(FakeServer.Answer.Json(403, """{"error":"Forbidden"}""")))
        assertEquals(HitoAPI.Problem.SignedOut, failure(FakeServer.Answer.Json(401, """{"error":"Sign in again"}""")))
        assertEquals(HitoAPI.Problem.Locked, failure(FakeServer.Answer.Json(423, """{"error":"Locked"}""")))
        assertEquals(
            HitoAPI.Problem.CredentialsRequired,
            failure(FakeServer.Answer.Json(409, """{"code":"plugin_credentials_required","message":"Connect again"}"""))
        )
    }

    @Test
    fun aBusyPlaybackProviderIsNotMistakenForAnUnavailableSource() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(
                    409,
                    """{"code":"provider_busy","message":"Try again shortly"}"""
                )
            )
        )
        try {
            playback(fake).acquire("r1")
            fail("Expected ProviderBusy")
        } catch (_: HitoAPI.Problem.ProviderBusy) {
        }
        assertEquals(1, fake.requests.count { it.line == "POST /api/v1/playback/leases" })
        assertFalse(fake.requests.any { it.line == "POST /api/v1/recordings/r1/sources/resolve" })
    }

    @Test
    fun aBadGatewayLeaseMayFallThroughToAnotherReadySourceButNeverMeansNoSource() = runTest {
        val nextWorks = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Sequence(
                    listOf(
                        FakeServer.Answer.Json(502, """{"error":"Provider gateway failed"}"""),
                        FakeServer.Answer.Json(200, lease)
                    )
                )
            )
        )
        assertEquals("s2", playback(nextWorks).prepare("r1").sourceId)

        val allFail = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(502, """{"error":"Provider gateway failed"}""")
            )
        )
        try {
            playback(allFail).prepare("r1")
            fail("Expected Unexpected(502)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(502, error.status)
        }
        assertEquals(2, allFail.requests.count { it.line == "POST /api/v1/playback/leases" })

        val fallbackDisabled = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(502, """{"error":"Provider gateway failed"}""")
            )
        )
        try {
            playback(fallbackDisabled).acquire("r1", allowingSourceFallback = false)
            fail("Expected Unexpected(502)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(502, error.status)
        }
        assertEquals(1, fallbackDisabled.requests.count { it.line == "POST /api/v1/playback/leases" })
    }

    @Test
    fun inconclusivePlaybackSourcesAndResolutionFailuresPropagate() = runTest {
        val listing = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(503, """{"error":"Unavailable"}""")
            )
        )
        try {
            playback(listing).acquire("r1")
            fail("Expected Unexpected(503)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(503, error.status)
        }

        val none = """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"""
        val resolution = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, none),
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(503, """{"error":"Unavailable"}""")
            )
        )
        try {
            playback(resolution).acquire("r1")
            fail("Expected Unexpected(503)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(503, error.status)
        }
    }

    @Test
    fun disabledFallbackStillResolvesWhenNoSourceIsReady() = runTest {
        val none = """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, none),
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(200, """{"outcome":"ready","sources":[]}""")
            )
        )
        try {
            playback(fake).acquire("r1", allowingSourceFallback = false)
            fail("Expected NoReadySource")
        } catch (_: Playback.Problem.NoReadySource) {
        }
        assertTrue(fake.requests.any { it.line == "POST /api/v1/recordings/r1/sources/resolve" })
        assertFalse(fake.requests.any { it.line == "POST /api/v1/playback/leases" })
    }

    @Test
    fun aResolutionOutageDoesNotMarkTheUpcomingTrackUnplayable() = runTest {
        val none = """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, none),
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(503, """{"error":"Unavailable"}""")
            )
        )
        val upcoming = Lookahead()
        try {
            playback(fake).acquire("r1")
            fail("Expected failure")
        } catch (error: Throwable) {
            assertNull(upcoming.missed("r1", Lookahead.Miss.from(error)))
        }
        assertNull(upcoming.target(listOf("r1", "r2")))
        assertEquals(0, upcoming.passing(listOf("r1", "r2"), on = Lookahead.Move.ENDED))
    }

    @Test
    fun renewingAnExistingLeasePropagatesServerOutages() = runTest {
        val audio = AudioRequest(
            leaseId = "6f0b7c1e-0000-4000-8000-000000000001",
            recordingId = "r1",
            sourceId = "s2",
            sourceLabel = "YouTube",
            url = address.url(listOf("api", "v1", "playback", "leases", "6f0b7c1e-0000-4000-8000-000000000001", "audio")),
            headers = emptyMap()
        )
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001" to FakeServer.Answer.Json(
                    503,
                    """{"error":"Unavailable"}"""
                )
            )
        )
        try {
            playback(fake).renew(audio)
            fail("Expected Unexpected(503)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(503, error.status)
        }
    }

    @Test
    fun theSourcesForATrackAreListedInTheListenersOrder() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources))
        )
        val listed = playback(fake).sources("r1")
        assertEquals(
            listOf(
                PlaybackSource(id = "s0", label = "YouTube", provider = "youtube", ready = false, bestGuess = true),
                PlaybackSource(id = "s1", label = "Local file", provider = "local", ready = true, bestGuess = false),
                PlaybackSource(
                    id = "s2",
                    label = "YouTube, second match",
                    provider = "youtube",
                    ready = true,
                    bestGuess = true
                )
            ),
            listed
        )
    }

    @Test
    fun aLocalSourceThatIsNotReadyHasNoFile() = runTest {
        val missing =
            """[{"id":"s1","recording_id":"r1","provider":"local","label":"Local file","ready":false,"can_prepare":false,"match_kind":"verified"}]"""
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, missing))
        )
        val listed = playback(fake).sources("r1")
        assertEquals(listOf(true), listed.map { it.missingFile })
    }

    @Test
    fun aThirdMatchFromTheSameProviderIsNamedSo() = runTest {
        val three =
            """[{"id":"a","recording_id":"r1","provider":"youtube","label":"YouTube","ready":true,"can_prepare":false,"match_kind":"verified"},{"id":"b","recording_id":"r1","provider":"youtube","label":"YouTube","ready":true,"can_prepare":false,"match_kind":"verified"},{"id":"c","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":false,"match_kind":"verified"}]"""
        val fake = FakeServer(
            routes = mapOf("GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, three))
        )
        val listed = playback(fake).sources("r1")
        assertEquals(listOf("YouTube", "YouTube, second match", "YouTube, third match"), listed.map { it.label })
    }

    @Test
    fun aChosenSourceIsLeasedEvenWhenAnotherComesFirst() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease)
            )
        )
        val audio = playback(fake).prepare("r1", source = "s2")
        assertEquals("s2", audio.sourceId)
        assertEquals(mapOf("recording_id" to "r1", "source_id" to "s2"), fake.requests.last().json)
    }

    @Test
    fun findingASourceSaysWhatHappened() = runTest {
        val request = UUID.fromString("7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11")
        fun answer(outcome: String): String =
            """{"request_id":"7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11","resolution_id":"8B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11","recording_id":"r1","outcome":"$outcome","sources":[]}"""

        val ready = FakeServer(
            routes = mapOf("POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(200, answer("ready")))
        )
        assertEquals(Playback.Finding.Found, playback(ready).find("r1", request = request))
        assertEquals(
            request.toString().uppercase(),
            ready.requests.first().json?.get("request_id")?.uppercase()
        )

        val none = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(200, answer("no_suitable_source"))
            )
        )
        assertEquals(Playback.Finding.NotFound("No source found"), playback(none).find("r1", request = request))

        val down = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(200, answer("provider_unavailable"))
            )
        )
        assertEquals(
            Playback.Finding.NotFound("The music service didn't answer"),
            playback(down).find("r1", request = request)
        )

        val local = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(404, """{"error":"Resource not found"}""")
            )
        )
        assertEquals(
            Playback.Finding.NotFound("No service knows this track"),
            playback(local).find("r1", request = request)
        )
    }

    @Test
    fun findingManyTracksReportsEachOneWithItsOwnRequest() = runTest {
        val server = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(
                    200,
                    """{"outcome":"ready","sources":[]}"""
                ),
                "POST /api/v1/recordings/r2/sources/resolve" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        val seen = LinkedHashMap<String, Playback.Finding>()
        val found = playback(server).find(listOf("r1", "r2")) { id, finding ->
            seen[id] = finding
        }
        assertEquals(1, found)
        assertEquals(
            mapOf(
                "r1" to Playback.Finding.Found,
                "r2" to Playback.Finding.NotFound("No service knows this track")
            ),
            seen
        )
        val requests = server.requests.mapNotNull { it.json?.get("request_id") }
        assertEquals(2, requests.size)
        assertEquals(2, requests.toSet().size)
    }

    @Test
    fun aTrackWithNoReadySourceIsLookedUpThenPlayed() = runTest {
        val none = """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Sequence(
                    listOf(FakeServer.Answer.Json(200, none), FakeServer.Answer.Json(200, sources))
                ),
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(
                    200,
                    """{"outcome":"ready","sources":[]}"""
                ),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease)
            )
        )
        val audio = playback(fake).acquire("r1")
        assertEquals("s1", audio.sourceId)
        assertEquals(
            listOf(
                "GET /api/v1/recordings/r1/playback-sources",
                "POST /api/v1/recordings/r1/sources/resolve",
                "GET /api/v1/recordings/r1/playback-sources",
                "POST /api/v1/playback/leases"
            ),
            fake.requests.map { it.line }
        )
    }

    @Test
    fun aTrackNoServiceCanFindSaysWhy() = runTest {
        val none = """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, none),
                "POST /api/v1/recordings/r1/sources/resolve" to FakeServer.Answer.Json(
                    200,
                    """{"outcome":"no_suitable_source","sources":[]}"""
                )
            )
        )
        try {
            playback(fake).acquire("r1")
            fail("Expected NotFound")
        } catch (error: Playback.Problem.NotFound) {
            assertEquals("No source found", error.reason)
            assertTrue(error.retryable)
        }
    }

    @Test
    fun onlyMissesThatMayPassAreRetried() = runTest {
        val none = """[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"""
        suspend fun miss(answer: FakeServer.Answer): Playback.Problem? {
            val fake = FakeServer(
                routes = mapOf(
                    "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, none),
                    "POST /api/v1/recordings/r1/sources/resolve" to answer
                )
            )
            return try {
                playback(fake).acquire("r1")
                null
            } catch (error: Playback.Problem) {
                error
            }
        }

        assertEquals(
            Playback.Problem.NotFound("The music service didn't answer", retryable = true),
            miss(FakeServer.Answer.Json(200, """{"outcome":"provider_unavailable","sources":[]}"""))
        )
        assertEquals(
            Playback.Problem.NotFound("You chose a source for this track. Change it in Source.", retryable = false),
            miss(FakeServer.Answer.Json(200, """{"outcome":"protected_choice","sources":[]}"""))
        )
        assertEquals(
            Playback.Problem.NotFound("The search was cancelled", retryable = false),
            miss(FakeServer.Answer.Json(200, """{"outcome":"cancelled","sources":[]}"""))
        )
        assertEquals(
            Playback.Problem.NotFound("No service knows this track", retryable = false),
            miss(FakeServer.Answer.Json(404, """{"error":"Resource not found"}"""))
        )
    }

    @Test
    fun aLeaseTheServerStillHoldsIsReusedForARebuild() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Json(200, lease),
                "GET /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001" to FakeServer.Answer.Json(200, lease)
            )
        )
        val audio = playback(fake).prepare("r1", source = "s2")
        val renewed = playback(fake).renew(audio)
        assertEquals(audio, renewed)
        assertEquals(1, fake.requests.count { it.line == "POST /api/v1/playback/leases" })
    }

    @Test
    fun anExpiredLeaseIsReplacedOnTheSameSource() = runTest {
        val fresh = """{"id":"6f0b7c1e-0000-4000-8000-000000000002","expires_at":1900000000}"""
        val fake = FakeServer(
            routes = mapOf(
                "GET /api/v1/recordings/r1/playback-sources" to FakeServer.Answer.Json(200, sources),
                "POST /api/v1/playback/leases" to FakeServer.Answer.Sequence(
                    listOf(FakeServer.Answer.Json(200, lease), FakeServer.Answer.Json(200, fresh))
                ),
                "GET /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        val audio = playback(fake).prepare("r1", source = "s2")
        val renewed = playback(fake).renew(audio)
        assertEquals("6f0b7c1e-0000-4000-8000-000000000002", renewed.leaseId)
        assertEquals("s2", renewed.sourceId)
        assertEquals("r1", renewed.recordingId)
        assertTrue(renewed.url.toString().endsWith("/api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000002/audio"))
        assertEquals(mapOf("recording_id" to "r1", "source_id" to "s2"), fake.requests.last().json)
    }

    @Test
    fun anUnreachableServerIsReportedWhenALeaseIsChecked() = runTest {
        val audio = AudioRequest(
            leaseId = "6f0b7c1e-0000-4000-8000-000000000001",
            recordingId = "r1",
            sourceId = "s2",
            sourceLabel = "YouTube",
            url = address.url(listOf("api", "v1", "playback", "leases", "6f0b7c1e-0000-4000-8000-000000000001", "audio")),
            headers = emptyMap()
        )
        val fake = FakeServer(
            routes = emptyMap(),
            failures = mapOf("http://192.168.1.20:8080" to FakeServer.Failure.CANNOT_CONNECT_TO_HOST)
        )
        try {
            playback(fake).renew(audio)
            fail("Expected NoAnswer")
        } catch (_: HitoAPI.Problem.NoAnswer) {
        }
    }

    @Test
    fun playbackCookieIsBoundToTheServerOriginAndLeasePath() {
        val address = ServerAddressInput.parse("https://music.example:9443").candidates[0]
        val lease = "6f0b7c1e-0000-4000-8000-000000000001"
        val url = address.url(listOf("api", "v1", "playback", "leases", lease, "audio"))
        val audio = AudioRequest(
            leaseId = lease,
            recordingId = "r1",
            sourceId = "s1",
            sourceLabel = "Service",
            url = url,
            headers = mapOf("Authorization" to "Bearer session-secret")
        )
        val api = HitoAPI(address = address, token = "session-secret")

        val cookie = audio.sessionCookie(assetUrl = url, api = api)
        assertNotNull(cookie)
        assertEquals("hito_session", cookie!!.name)
        assertEquals("session-secret", cookie.value)
        assertEquals("music.example", cookie.domain)
        assertEquals("/api/v1/playback/leases/$lease/audio", cookie.path)
        assertTrue(cookie.secure)
        assertFalse(cookie.persistent)

        val wrongHost = ServerAddress(origin = "https://other.example:9443")
        val wrongPort = ServerAddress(origin = "https://music.example:9444")
        assertNull(audio.sessionCookie(wrongHost.url(listOf("api", "v1", "playback", "leases", lease, "audio")), api))
        assertNull(audio.sessionCookie(wrongPort.url(listOf("api", "v1", "playback", "leases", lease, "audio")), api))
    }

    @Test
    fun playbackCookieRejectsAUrlOutsideTheExactLeasePathOrWithoutMatchingAuthorization() {
        val address = ServerAddressInput.parse("http://music.example:8080").candidates[0]
        val lease = "6f0b7c1e-0000-4000-8000-000000000001"
        val url = address.url(listOf("api", "v1", "playback", "leases", lease, "audio", "other"))
        val wrongPath = AudioRequest(
            leaseId = lease,
            recordingId = "r1",
            sourceId = "s1",
            sourceLabel = "Service",
            url = url,
            headers = mapOf("Authorization" to "Bearer session-secret")
        )
        val api = HitoAPI(address = address, token = "session-secret")
        assertNull(wrongPath.sessionCookie(url, api))

        val validUrl = address.url(listOf("api", "v1", "playback", "leases", lease, "audio"))
        val wrongAuthorization = AudioRequest(
            leaseId = lease,
            recordingId = "r1",
            sourceId = "s1",
            sourceLabel = "Service",
            url = validUrl,
            headers = mapOf("Authorization" to "Bearer another-secret")
        )
        assertNull(wrongAuthorization.sessionCookie(validUrl, api))
    }
}
