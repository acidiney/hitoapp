package app.hito.kit.library

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class LikesTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    @Test
    fun likingATrackSendsOneAcknowledgedChange() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        Likes(api = HitoAPI(address = address, token = "session-token-1", client = fake.client), device = "device-1")
            .setLiked("r1", true)
        val request = fake.requests.first()
        assertEquals("1", request.header("x-hito-request"))
        val body = request.jsonObject!!
        assertEquals("device-1", body["device_id"]?.jsonPrimitive?.content)
        val operation = body["operations"]!!.jsonArray.first().jsonObject
        val action = operation["action"]!!.jsonObject
        assertEquals("like_set", action["kind"]?.jsonPrimitive?.content)
        assertEquals("r1", action["recording_id"]?.jsonPrimitive?.content)
        assertEquals(true, action["liked"]?.jsonPrimitive?.boolean)
    }

    @Test
    fun aChangeTheServerDidNotAcknowledgeFails() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Json(200, """{"acknowledged":[]}""")))
        val thrown = runCatching {
            Likes(api = HitoAPI(address = address, token = "session-token-1", client = fake.client), device = "device-1")
                .setLiked("r1", false)
        }.exceptionOrNull()
        assertEquals(Likes.Problem.NotAcknowledged, thrown)
    }
}
