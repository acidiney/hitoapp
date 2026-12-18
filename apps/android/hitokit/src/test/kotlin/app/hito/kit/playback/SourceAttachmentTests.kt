package app.hito.kit.playback

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SourceAttachmentTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun attachment(fake: FakeServer): SourceAttachment =
        SourceAttachment(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private val candidate = SourceAttachment.Candidate(
        installationId = "p1",
        installationRevision = 2,
        providerRecordingId = "t9"
    )

    @Test
    fun aMatchIsReviewedBeforeItIsAdded() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/review" to FakeServer.Answer.Json(
                    200,
                    """{"review_stamp":"stamp-1","candidate":{"id":"t9","title":"Song","artist":"Band","duration_ms":201000,"release":{"id":"a1","title":"Record","artist":"Band"}}}"""
                )
            )
        )
        val review = attachment(fake).review("r1", candidate)
        assertEquals("stamp-1", review.stamp)
        assertEquals("Song", review.title)
        assertEquals("Record", review.album)
        val body = fake.requests.first().jsonObject!!
        assertEquals("p1", body["installation_id"]?.jsonPrimitive?.content)
        assertEquals(2, body["installation_revision"]?.jsonPrimitive?.int)
        assertEquals("t9", body["provider_recording_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun addingSendsTheReviewedCandidateAndItsStamp() = runTest {
        val recording =
            """{"id":"r1","library_id":"l1","title":"Song","inherited_title":"Song","inherited_artist":"Band","artist":"Band","duration_ms":200000,"available":false,"plays_from_services":true,"liked":false,"album":null,"release_id":null}"""
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/attach" to FakeServer.Answer.Json(200, recording)
            )
        )
        val track = attachment(fake).attach("r1", candidate, stamp = "stamp-1")
        assertTrue(track.playsFromServices)
        val body = fake.requests.first().jsonObject!!
        assertEquals("stamp-1", body["review_stamp"]?.jsonPrimitive?.content)
        assertEquals("t9", body["candidate"]?.jsonObject?.get("provider_recording_id")?.jsonPrimitive?.content)
    }

    @Test
    fun aPastedLinkIsLookedUpThroughTheChosenService() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/lookup" to FakeServer.Answer.Json(
                    200,
                    """{"installation_id":"p1","installation_revision":2,"provider_recording_id":"t9"}"""
                )
            )
        )
        val found = attachment(fake).lookup(
            "r1",
            installationId = "p1",
            revision = 2,
            reference = "  https://service.invalid/track/9  "
        )
        assertEquals(candidate, found)
        val body = fake.requests.first().jsonObject!!
        assertEquals("p1", body["installation_id"]?.jsonPrimitive?.content)
        assertEquals(2, body["installation_revision"]?.jsonPrimitive?.int)
        assertEquals("https://service.invalid/track/9", body["reference"]?.jsonPrimitive?.content)
    }

    @Test
    fun aLinkTheServiceCannotFindSaysSo() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/lookup" to FakeServer.Answer.Json(404, """{"error":"Not found"}""")
            )
        )
        try {
            attachment(fake).lookup("r1", installationId = "p1", revision = 2, reference = "https://service.invalid/x")
            fail("Expected LinkNotFound")
        } catch (_: SourceAttachment.Problem.LinkNotFound) {
        }
        assertEquals(
            "The service couldn't find a track at that link. Check the link and try again.",
            SourceAttachment.Problem.LinkNotFound.messageText
        )
    }

    @Test
    fun lengthsAreComparedLikeTheWeb() {
        assertEquals(
            SourceAttachment.Comparison(text = "The lengths match.", close = true),
            SourceAttachment.compare(saved = 200_000, candidate = 202_500)
        )
        assertEquals(
            SourceAttachment.Comparison(text = "The candidate is 30 seconds longer than your saved track.", close = false),
            SourceAttachment.compare(saved = 200_000, candidate = 230_000)
        )
        assertEquals(
            SourceAttachment.Comparison(text = "The candidate is 2:00 shorter than your saved track.", close = false),
            SourceAttachment.compare(saved = 200_000, candidate = 80_000)
        )
        assertEquals(
            SourceAttachment.Comparison(text = "The candidate does not give a length.", close = false),
            SourceAttachment.compare(saved = 200_000, candidate = null)
        )
        assertNull(SourceAttachment.compare(saved = null, candidate = 1000))
    }

    @Test
    fun aTrackOutsideYourOwnLibraryCannotTakeASource() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/review" to FakeServer.Answer.Json(
                    404,
                    """{"error":"Resource not found"}"""
                )
            )
        )
        try {
            attachment(fake).review("r1", candidate)
            fail("Expected NotYours")
        } catch (_: SourceAttachment.Problem.NotYours) {
        }
        assertEquals(
            "Sources can only be added to tracks in your own library.",
            SourceAttachment.Problem.NotYours.messageText
        )
    }

    @Test
    fun aMatchAlreadyOnAnotherTrackIsRefused() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/review" to FakeServer.Answer.Json(409, """{"error":"Conflict"}""")
            )
        )
        try {
            attachment(fake).review("r1", candidate)
            fail("Expected Taken")
        } catch (_: SourceAttachment.Problem.Taken) {
        }
    }

    @Test
    fun aServiceThatNeedsItsCredentialsIsNotReportedAsTaken() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "POST /api/v1/recordings/r1/sources/review" to FakeServer.Answer.Json(
                    409,
                    """{"error":"Credentials required","code":"plugin_credentials_required","plugin_connection":{"installation_id":"i1","installation_revision":2}}"""
                )
            )
        )
        try {
            attachment(fake).review("r1", candidate)
            fail("Expected CredentialsRequired")
        } catch (_: HitoAPI.Problem.CredentialsRequired) {
        }
    }
}
