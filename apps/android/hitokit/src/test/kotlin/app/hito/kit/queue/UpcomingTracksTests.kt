package app.hito.kit.queue

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.library.Track
import app.hito.kit.playback.ElapsedTime
import app.hito.kit.playback.InMemoryKeyValueStore
import java.util.UUID
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UpcomingTracksTests {
    private val start: ElapsedTime = ElapsedTime(Duration.ZERO)
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val upcomingRoute = "POST /api/v1/playback/upcoming"
    private val automaticRoute = "/api/v1/account/automatic-copies"

    private fun at(seconds: Double): ElapsedTime =
        start + (seconds * 1000.0).roundToLong().milliseconds

    private val settle: Double
        get() = AnnouncementPace.SETTLE.toDouble(DurationUnit.SECONDS)

    private val spacing: Double
        get() = AnnouncementPace.SPACING.toDouble(DurationUnit.SECONDS)

    private fun track(id: String): Track = Track(
        id = id,
        title = id,
        artist = "Fixture Band",
        album = null,
        releaseId = null,
        durationMs = 1000,
        available = true,
        playsFromServices = true,
        liked = false
    )

    private fun queue(ids: List<String>, at: Int = 0): PlayQueue {
        val q = PlayQueue()
        q.start(ids.map(::track), at = at, from = "Fixture Album")
        return q
    }

    private fun upcoming(fake: FakeServer): UpcomingTracks =
        UpcomingTracks(
            api = HitoAPI(address = address, token = "session-token-1", client = fake.client),
            client = "android-fixture-device"
        )

    private fun copies(fake: FakeServer): AutomaticCopies =
        AutomaticCopies(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    @Test
    fun anAnnouncementNamesThePlayingTrackAndTheNextTwoInPlayOrder() {
        val playing = queue(listOf("a", "b", "c", "d"))
        assertEquals(Announcement(current = "a", upcoming = listOf("b", "c")), Announcement(playing, playing = true))
        playing.playNext(track("x"))
        assertEquals(Announcement(current = "a", upcoming = listOf("x", "b")), Announcement(playing, playing = true))
        assertEquals(Announcement.STOPPED, Announcement(playing, playing = false))
        assertEquals(Announcement(current = null, upcoming = emptyList()), Announcement.STOPPED)
    }

    @Test
    fun repeatAndTheEndOfTheListChangeWhatComesNext() {
        val playing = queue(listOf("a", "b", "c"), at = 2)
        assertEquals(emptyList<String>(), Announcement(playing, playing = true).upcoming)
        playing.repeatMode = PlayQueue.RepeatMode.LIST
        assertEquals(listOf("a", "b"), Announcement(playing, playing = true).upcoming)
        playing.repeatMode = PlayQueue.RepeatMode.TRACK
        assertEquals(Announcement(current = "c", upcoming = emptyList()), Announcement(playing, playing = true))
    }

    @Test
    fun aTrackStartIsAnnouncedOnceItSettles() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b", "c")), at = at(0.0))
        assertEquals(at(settle), pace.due)
        assertNull(pace.take(at = at(settle - 0.1)))
        assertEquals(Announcement(current = "a", upcoming = listOf("b", "c")), pace.take(at = at(settle)))
        assertNull(pace.due)
    }

    @Test
    fun nothingIsSentWhenNothingHasPlayed() {
        val pace = AnnouncementPace()
        pace.want(Announcement.STOPPED, at = at(0.0))
        assertNull(pace.due)
        assertNull(pace.take(at = at(100.0)))
    }

    @Test
    fun theSameAnnouncementIsNotSentAgain() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle))
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(10.0))
        assertNull(pace.due)
        assertNull(pace.take(at = at(20.0)))
    }

    @Test
    fun aQueueEditThatChangesTheNextTwoIsAnnouncedAgain() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b", "c")), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle))
        pace.want(Announcement(current = "a", upcoming = listOf("c", "b")), at = at(10.0))
        assertEquals(Announcement(current = "a", upcoming = listOf("c", "b")), pace.take(at = at(10.0 + settle)))
    }

    @Test
    fun rapidSkipsAreCollapsedIntoTheLastOne() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b", "c")), at = at(0.0))
        pace.want(Announcement(current = "b", upcoming = listOf("c", "d")), at = at(0.3))
        pace.want(Announcement(current = "c", upcoming = listOf("d", "e")), at = at(0.6))
        assertNull(pace.take(at = at(settle)))
        assertEquals(at(0.6 + settle), pace.due)
        assertEquals(Announcement(current = "c", upcoming = listOf("d", "e")), pace.take(at = at(0.6 + settle)))
    }

    @Test
    fun repeatingAnUnchangedWishDoesNotPostponeIt() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.5))
        assertEquals(at(settle), pace.due)
    }

    @Test
    fun stoppingAfterAnAnnouncementSendsNoCurrentTrack() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle))
        pace.want(Announcement.STOPPED, at = at(30.0))
        assertEquals(Announcement.STOPPED, pace.take(at = at(30.0 + settle)))
    }

    @Test
    fun stoppingBeforeAnythingWasSentSendsNothing() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        pace.want(Announcement.STOPPED, at = at(0.2))
        assertNull(pace.due)
    }

    @Test
    fun aStopIsSentAtOnceWhenThePlayerGoesAway() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle))
        assertEquals(Announcement.STOPPED, pace.flush(Announcement.STOPPED, at = at(settle + 0.1)))
        assertNull(pace.due)
    }

    @Test
    fun aStopIsNotFlushedWhenNothingWasAnnouncedOrTheServerAskedToWait() {
        val idle = AnnouncementPace()
        assertNull(idle.flush(Announcement.STOPPED, at = at(0.0)))
        val limited = AnnouncementPace()
        limited.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        limited.take(at = at(settle))
        limited.finished(AnnouncementPace.Outcome.Delivered, at = at(settle))
        limited.want(Announcement(current = "b", upcoming = emptyList()), at = at(5.0))
        limited.take(at = at(5.0 + settle))
        limited.finished(AnnouncementPace.Outcome.Limited(retryAfter = 30.seconds), at = at(5.0 + settle))
        assertNull(limited.flush(Announcement.STOPPED, at = at(10.0)))
    }

    @Test
    fun announcementsAreSpacedSoOneDeviceStaysUnderTheServerLimit() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle))
        pace.want(Announcement(current = "b", upcoming = emptyList()), at = at(settle))
        assertEquals(at(settle + spacing), pace.due)
        assertTrue(spacing >= 2.0)
    }

    @Test
    fun aChangeWhileOneIsInFlightWaitsForTheAnswer() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        assertNotNull(pace.take(at = at(settle)))
        pace.want(Announcement(current = "b", upcoming = emptyList()), at = at(settle + 0.1))
        assertNull(pace.due)
        assertNull(pace.take(at = at(10.0)))
        pace.finished(AnnouncementPace.Outcome.Delivered, at = at(10.0))
        assertEquals(Announcement(current = "b", upcoming = emptyList()), pace.take(at = at(10.0)))
    }

    @Test
    fun aStopRequestedDuringAnAnnouncementIsSentAfterItFinishes() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        assertEquals(Announcement(current = "a", upcoming = listOf("b")), pace.take(at = at(settle)))
        assertNull(pace.flush(Announcement.STOPPED, at = at(settle + 0.1)))
        assertEquals(Announcement.STOPPED, pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle + 0.2)))
        assertNull(pace.take(at = at(settle + 0.2)))
        assertNull(pace.finished(AnnouncementPace.Outcome.Delivered, at = at(settle + 0.3)))
        assertNull(pace.due)
    }

    @Test
    fun aLimitedAnnouncementWaitsForTheServersRetryAfter() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = listOf("b")), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Limited(retryAfter = 17.seconds), at = at(settle))
        assertEquals(at(settle + 17.0), pace.due)
        pace.want(Announcement(current = "b", upcoming = listOf("c")), at = at(5.0))
        assertEquals(at(settle + 17.0), pace.due)
        assertNull(pace.take(at = at(settle + 16.0)))
        assertEquals(Announcement(current = "b", upcoming = listOf("c")), pace.take(at = at(settle + 17.0)))
    }

    @Test
    fun aLimitWithoutRetryAfterWaitsAMinute() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Limited(retryAfter = null), at = at(settle))
        assertEquals(at(settle + 60.0), pace.due)
    }

    @Test
    fun anUnansweredAnnouncementIsTriedAgainLater() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Failed, at = at(settle))
        val wait = AnnouncementPace.FAILURE_WAIT.toDouble(DurationUnit.SECONDS)
        assertTrue(wait >= 10.0)
        assertEquals(at(settle + wait), pace.due)
        assertEquals(Announcement(current = "a", upcoming = emptyList()), pace.take(at = at(settle + wait)))
    }

    @Test
    fun aRejectedAnnouncementIsNotRepeated() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Rejected, at = at(settle))
        assertNull(pace.due)
        pace.want(Announcement(current = "b", upcoming = emptyList()), at = at(10.0))
        assertEquals(Announcement(current = "b", upcoming = emptyList()), pace.take(at = at(10.0 + settle)))
    }

    @Test
    fun aServerWithoutTheRouteIsNeverAskedAgain() {
        val pace = AnnouncementPace()
        pace.want(Announcement(current = "a", upcoming = emptyList()), at = at(0.0))
        pace.take(at = at(settle))
        pace.finished(AnnouncementPace.Outcome.Unsupported, at = at(settle))
        pace.want(Announcement(current = "b", upcoming = emptyList()), at = at(10.0))
        assertNull(pace.due)
        assertNull(pace.take(at = at(100.0)))
    }

    @Test
    fun anAnnouncementSendsTheTagThePlayingTrackAndTheNextTwo() = runTest {
        val fake = FakeServer(routes = mapOf(upcomingRoute to FakeServer.Answer.Text(204, "")))
        val outcome = upcoming(fake).announce(Announcement(current = "r1", upcoming = listOf("r2", "r3", "r4")))
        assertEquals(AnnouncementPace.Outcome.Delivered, outcome)
        val sent = fake.requests.first()
        assertEquals(upcomingRoute, sent.line)
        assertEquals("Bearer session-token-1", sent.authorization)
        assertTrue(sent.header("Content-Type")?.startsWith("application/json") == true)
        val body = sent.jsonObject!!
        assertEquals("android-fixture-device", body["client"]?.jsonPrimitive?.content)
        assertEquals("r1", body["current"]?.jsonPrimitive?.content)
        assertEquals(listOf("r2", "r3"), body["recording_ids"]?.jsonArray?.map { it.jsonPrimitive.content })
        assertEquals(setOf("client", "current", "recording_ids"), body.keys)
    }

    @Test
    fun aStopSendsANullCurrentTrack() = runTest {
        val fake = FakeServer(routes = mapOf(upcomingRoute to FakeServer.Answer.Text(204, "")))
        upcoming(fake).announce(Announcement.STOPPED)
        val body = fake.requests.first().jsonObject!!
        assertEquals(JsonNull, body["current"])
        assertEquals(emptyList<String>(), body["recording_ids"]?.jsonArray?.map { it.jsonPrimitive.content })
    }

    @Test
    fun eachAnswerHasAnOutcome() = runTest {
        suspend fun outcome(answer: FakeServer.Answer): AnnouncementPace.Outcome =
            upcoming(FakeServer(routes = mapOf(upcomingRoute to answer)))
                .announce(Announcement(current = "r1", upcoming = emptyList()))

        assertEquals(
            AnnouncementPace.Outcome.Limited(retryAfter = 17.seconds),
            outcome(FakeServer.Answer.Headed(429, """{"error":"Too many requests"}""", mapOf("Retry-After" to "17")))
        )
        assertEquals(
            AnnouncementPace.Outcome.Limited(retryAfter = null),
            outcome(FakeServer.Answer.Json(429, """{"error":"Too many requests"}"""))
        )
        assertEquals(
            AnnouncementPace.Outcome.Rejected,
            outcome(FakeServer.Answer.Json(422, """{"error":"Announce at most 2 upcoming recordings"}"""))
        )
        assertEquals(AnnouncementPace.Outcome.Unsupported, outcome(FakeServer.Answer.Text(404, "not found")))
        assertEquals(AnnouncementPace.Outcome.Failed, outcome(FakeServer.Answer.Json(401, """{"error":"signed out"}""")))
        assertEquals(AnnouncementPace.Outcome.Failed, outcome(FakeServer.Answer.Json(500, """{"error":"internal"}""")))
    }

    @Test
    fun anUnreachableServerFailsWithoutThrowing() = runTest {
        val fake = FakeServer(
            routes = emptyMap(),
            failures = mapOf("http://192.168.1.20:8080" to FakeServer.Failure.CANNOT_CONNECT_TO_HOST)
        )
        assertEquals(
            AnnouncementPace.Outcome.Failed,
            upcoming(fake).announce(Announcement(current = "r1", upcoming = emptyList()))
        )
    }

    @Test
    fun eachAccountKeepsItsOwnDeviceTag() {
        val store = InMemoryKeyValueStore()
        val first = UpcomingTracks.clientTag(store = store, account = "http://server|u1")
        assertEquals(first, UpcomingTracks.clientTag(store = store, account = "http://server|u1"))
        assertNotEquals(first, UpcomingTracks.clientTag(store = store, account = "http://server|u2"))
        assertTrue(first.startsWith("android-"))
        assertTrue(first.length in 1..64)
        assertTrue(first.all { it.code < 128 && (it.isLetterOrDigit() || "-_.:".contains(it)) })
        UpcomingTracks.clearClientTag(store = store, account = "http://server|u1")
        assertNotEquals(first, UpcomingTracks.clientTag(store = store, account = "http://server|u1"))
    }

    @Test
    fun theSettingShowsTheSpaceUsedAgainstTheBudget() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "GET $automaticRoute" to FakeServer.Answer.Json(
                    200,
                    """{"keep_played_tracks":true,"used_bytes":1288490189,"budget_bytes":5368709120}"""
                )
            )
        )
        val setting = copies(fake).load()!!
        assertTrue(setting.on)
        assertEquals(1_288_490_189L, setting.usedBytes)
        assertEquals(5_368_709_120L, setting.budgetBytes)
        assertEquals("1.2 GiB of 5 GiB", setting.space)
    }

    @Test
    fun aServerWithoutTheSettingHidesIt() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET $automaticRoute" to FakeServer.Answer.Json(404, """{"error":"not found"}"""))
        )
        assertNull(copies(fake).load())
    }

    @Test
    fun otherFailuresAreNotHidden() = runTest {
        val fake = FakeServer(
            routes = mapOf("GET $automaticRoute" to FakeServer.Answer.Json(500, """{"error":"internal"}"""))
        )
        try {
            copies(fake).load()
            fail("Expected Unexpected(500)")
        } catch (error: HitoAPI.Problem.Unexpected) {
            assertEquals(500, error.status)
        }
    }

    @Test
    fun turningItOffSavesAndReturnsTheNewSpace() = runTest {
        val fake = FakeServer(
            routes = mapOf(
                "PUT $automaticRoute" to FakeServer.Answer.Json(
                    200,
                    """{"keep_played_tracks":false,"used_bytes":0,"budget_bytes":5368709120}"""
                )
            )
        )
        val setting = copies(fake).set(false)
        assertFalse(setting.on)
        assertEquals("0 MiB of 5 GiB", setting.space)
        val sent = fake.requests.first()
        assertEquals("PUT $automaticRoute", sent.line)
        assertEquals(false, sent.jsonObject?.get("keep_played_tracks")?.jsonPrimitive?.boolean)
        assertEquals(1, sent.jsonObject?.size)
    }

    @Test
    fun smallAmountsReadInMegabytes() {
        assertEquals("50 MiB of 1 GiB", KeepPlayedTracks(on = true, usedBytes = 52_428_800L, budgetBytes = 1_073_741_824L).space)
        assertEquals("1.1 GiB of 5 GiB", KeepPlayedTracks(on = true, usedBytes = 1_234_567_890L, budgetBytes = 5_368_709_120L).space)
        assertEquals("1.9 GiB of 5 GiB", KeepPlayedTracks(on = true, usedBytes = 2_090_000_000L, budgetBytes = 5_368_709_120L).space)
    }

    @Test
    fun noBudgetSaysTheAdministratorSetNoSpace() {
        assertEquals(
            "Your administrator has set no space for played tracks.",
            KeepPlayedTracks(on = true, usedBytes = 0L, budgetBytes = 0L).space
        )
    }
}
