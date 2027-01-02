package app.hito.android.player

import app.hito.android.core.ArtworkCache
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddress
import app.hito.kit.library.Track
import app.hito.kit.playback.InMemoryKeyValueStore
import app.hito.kit.playback.VolumeLevelling
import app.hito.kit.playback.PlaybackInterruption
import app.hito.kit.playback.SleepTimer
import app.hito.kit.playback.StreamingQuality
import app.hito.kit.queue.PlayQueue
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakePlaybackEngine : PlaybackEngine {
    data class FakeItem(val url: HttpUrl?, val file: File? = null, var failed: Boolean = false)

    private var engineListener: PlaybackEngine.Listener? = null
    val items = ArrayList<FakeItem>()
    val staged = CountDownLatch(1)
    var playCalls = 0
    var pauseCalls = 0
    var lastSeekSeconds: Double? = null
    var lastLevel = 1f
    var allowAudioActivation = true
    var lastFade = 1f
    override var isPlaying: Boolean = false
    override var isReady: Boolean = false
    override var currentPositionSeconds: Double = 0.0
    override var currentDurationSeconds: Double? = null
    override var playbackRate: Float = 1f

    override val currentItemId: Any?
        get() = items.firstOrNull()

    override fun setListener(listener: PlaybackEngine.Listener?) {
        this.engineListener = listener
    }

    override fun prepareItem(url: HttpUrl, headers: Map<String, String>): Any = FakeItem(url)

    override fun prepareItem(file: File): Any = FakeItem(url = null, file = file)

    override fun replaceItems(item: Any?) {
        items.clear()
        if (item is FakeItem) {
            items.add(item)
            isReady = true
        } else {
            isReady = false
        }
    }

    override fun insertAfterCurrent(item: Any): Boolean {
        if (item !is FakeItem || items.isEmpty()) return false
        items.add(item)
        staged.countDown()
        return true
    }

    override fun removeItem(item: Any) {
        items.removeAll { it === item }
    }

    override fun advanceToNextItem(expectedItem: Any): Boolean {
        val idx = items.indexOfFirst { it === expectedItem }
        if (idx < 0) return false
        repeat(idx) { items.removeAt(0) }
        return true
    }

    fun playIntoNextItem() {
        val finished = items.removeAt(0)
        engineListener?.onItemAdvanced(from = finished, to = items.first())
    }

    override fun containsItem(item: Any): Boolean = items.any { it === item }

    override fun isItemFailed(item: Any): Boolean = (item as? FakeItem)?.failed ?: true

    override fun play() {
        playCalls += 1
        isPlaying = true
        engineListener?.onEngineStateChanged(isPlaying = true, isBuffering = false, isReady = isReady)
    }

    override fun pause() {
        pauseCalls += 1
        isPlaying = false
        engineListener?.onEngineStateChanged(isPlaying = false, isBuffering = false, isReady = isReady)
    }

    override fun seekTo(seconds: Double) {
        lastSeekSeconds = seconds
        currentPositionSeconds = seconds
    }

    override fun setPlaybackSpeed(speed: Float) {
        playbackRate = speed
    }

    override fun setFade(level: Float) {
        lastFade = level
    }

    override fun setLevel(level: Float) {
        lastLevel = level
    }

    override fun activateAudioSession(): Boolean = allowAudioActivation

    override fun deactivateAudioSession() {}

    override fun updateNowPlaying(
        track: Track?,
        durationSec: Double,
        positionSec: Double,
        rate: Double,
        artwork: ByteArray?
    ) {}

    override fun release() {
        items.clear()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HitoPlayerTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun track(id: String, title: String = "Song $id", durationMs: Int = 180_000): Track =
        Track(
            id = id,
            title = title,
            artist = "Artist",
            album = "Album",
            releaseId = "rel-1",
            durationMs = durationMs,
            available = true,
            playsFromServices = false,
            liked = false
        )

    private fun newPlayer(
        scope: TestScope,
        account: String = "acct-1",
        store: InMemoryKeyValueStore = InMemoryKeyValueStore(),
        engine: FakePlaybackEngine = FakePlaybackEngine()
    ): Pair<HitoPlayer, FakePlaybackEngine> {
        val address = ServerAddress(server.url("/").toString().trimEnd('/'))
        val api = HitoAPI(address, token = "tok-1")
        val player = HitoPlayer(
            api = api,
            account = account,
            artworkCache = ArtworkCache(),
            store = store,
            engine = engine,
            scope = scope.backgroundScope
        )
        return player to engine
    }

    private suspend fun awaitState(player: HitoPlayer, target: HitoPlayer.State) {
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                player.state.first { it == target }
            }
        }
    }

    private fun recordingPaths(seen: MutableList<String> = CopyOnWriteArrayList()) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                seen.add(path)
                return when {
                    path == "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    path.endsWith("/playback-sources") -> MockResponse().setResponseCode(200)
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true}]""")
                    path == "/api/v1/playback/leases" -> MockResponse().setResponseCode(200)
                        .setBody("""{"id":"33333333-3333-3333-3333-333333333333"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test
    fun aTrackOnThePhonePlaysWithoutAskingTheServerForAudio() = runTest(UnconfinedTestDispatcher()) {
        val seen = CopyOnWriteArrayList<String>()
        recordingPaths(seen)
        val (player, engine) = newPlayer(this)
        val files = mapOf("rec-1" to File("one.mp3"), "rec-2" to File("two.mp3"))
        player.copyOnPhone = { files[it] }

        player.play(listOf(track("rec-1"), track("rec-2")), at = 0, from = "Library")

        assertEquals(HitoPlayer.State.Playing, player.state.value)
        assertTrue(player.playingCopy.value)
        assertEquals(File("one.mp3"), engine.items.single().file)

        player.onPositionTick(170.0, 180.0)
        player.onItemEnded(engine.currentItemId!!)

        assertEquals("rec-2", player.current?.id)
        assertEquals(File("two.mp3"), engine.items.single().file)
        assertTrue(seen.none { it.contains("playback-sources") || it.contains("/leases") })
    }

    @Test
    fun aCopyThatDoesNotPlayHandsOverToTheServer() = runTest(UnconfinedTestDispatcher()) {
        recordingPaths()
        val (player, engine) = newPlayer(this)
        player.copyOnPhone = { File("broken.mp3") }
        player.play(listOf(track("rec-1")), at = 0, from = "Library")
        player.onPositionTick(12.0, 180.0)

        player.onItemFailed(engine.currentItemId!!)
        awaitState(player, HitoPlayer.State.Playing)

        assertFalse(player.playingCopy.value)
        assertEquals("src-1", player.sourceId.value)
        assertNotNull(engine.items.single().url)
        assertEquals(12.0, engine.lastSeekSeconds ?: -1.0, 0.01)
        assertTrue(player.notice.value.orEmpty().contains("on this phone didn't play"))
    }

    @Test
    fun seekBeforeRestorePlaybackAppliesResumePositionOnPlay() = runTest(UnconfinedTestDispatcher()) {
        val store = InMemoryKeyValueStore()
        val track1 = track("rec-1", durationMs = 200_000)
        val leaseId = "11111111-1111-1111-1111-111111111111"

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    "/api/v1/recordings/lookup" -> MockResponse().setResponseCode(200)
                        .setBody("""[{"id":"rec-1","title":"Song rec-1","artist":"Artist","album":"Album","release_id":"rel-1","duration_ms":200000,"available":true,"plays_from_services":false,"liked":false}]""")
                    "/api/v1/recordings/rec-1/playback-sources" -> MockResponse().setResponseCode(200)
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true}]""")
                    "/api/v1/playback/leases" -> MockResponse().setResponseCode(200)
                        .setBody("""{"id":"$leaseId"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (player, engine) = newPlayer(this, store = store)
        player.play(listOf(track1), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)
        player.pause()
        engine.replaceItems(null)

        player.seek(42.0)
        assertEquals(42.0, player.positionSec.value, 0.01)

        player.toggle()
        awaitState(player, HitoPlayer.State.Playing)
        assertEquals(42.0, engine.lastSeekSeconds ?: -1.0, 0.01)
    }

    @Test
    fun interruptionPreservesPauseIntentAndResumesOnlyWhenWasPlaying() = runTest(UnconfinedTestDispatcher()) {
        val leaseId = "22222222-2222-2222-2222-222222222222"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    "/api/v1/recordings/rec-1/playback-sources" -> MockResponse().setResponseCode(200)
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true}]""")
                    "/api/v1/playback/leases" -> MockResponse().setResponseCode(200)
                        .setBody("""{"id":"$leaseId"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (player, _) = newPlayer(this)
        player.play(listOf(track("rec-1")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)

        player.onAudioFocusChanged(PlaybackInterruption.Event.BEGAN, shouldResume = false)
        assertEquals(HitoPlayer.State.Paused, player.state.value)

        player.onAudioFocusChanged(PlaybackInterruption.Event.ENDED, shouldResume = true)
        assertEquals(HitoPlayer.State.Playing, player.state.value)

        player.pause()
        assertEquals(HitoPlayer.State.Paused, player.state.value)
        player.onAudioFocusChanged(PlaybackInterruption.Event.BEGAN, shouldResume = false)
        player.onAudioFocusChanged(PlaybackInterruption.Event.ENDED, shouldResume = true)
        assertEquals(HitoPlayer.State.Paused, player.state.value)
    }

    @Test
    fun noisyRoutePausesPlayingTrackAndSkipsWhenPaused() = runTest(UnconfinedTestDispatcher()) {
        val leaseId = "33333333-3333-3333-3333-333333333333"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    "/api/v1/recordings/rec-1/playback-sources" -> MockResponse().setResponseCode(200)
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true}]""")
                    "/api/v1/playback/leases" -> MockResponse().setResponseCode(200)
                        .setBody("""{"id":"$leaseId"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (player, _) = newPlayer(this)
        player.play(listOf(track("rec-1")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)

        player.onRouteOldDeviceUnavailable()
        assertEquals(HitoPlayer.State.Paused, player.state.value)
    }

    @Test
    fun sourceFallbackToggleHonoredOnFailure() = runTest(UnconfinedTestDispatcher()) {
        val lease1 = "44444444-4444-4444-4444-444444444444"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":false,"entries":[]}""")
                    "/api/v1/recordings/rec-1/playback-sources" -> MockResponse().setResponseCode(200)
                        .setBody("""[{"id":"src-1","label":"First","provider":"local","ready":true},{"id":"src-2","label":"Second","provider":"plugin","ready":true}]""")
                    "/api/v1/playback/leases" -> MockResponse().setResponseCode(200)
                        .setBody("""{"id":"$lease1"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (player, engine) = newPlayer(this)
        player.play(listOf(track("rec-1")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)
        val item = engine.currentItemId!!
        player.pause()
        player.onItemFailed(item)
        awaitState(player, HitoPlayer.State.Idle)
        assertTrue(player.notice.value?.contains("Trying the next source is off in Settings") == true)
    }

    @Test
    fun movingToALeasedTrackSilencesTheOldOneWhileItsQualityIsConfirmed() = runTest(UnconfinedTestDispatcher()) {
        val leases = mapOf(
            "rec-1" to "55555555-5555-5555-5555-555555555555",
            "rec-2" to "66666666-6666-6666-6666-666666666666"
        )
        val confirming = CountDownLatch(1)
        val confirmed = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/v1/source-preferences" -> MockResponse()
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    path.endsWith("/playback-sources") -> MockResponse()
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true}]""")
                    path == "/api/v1/playback/leases" -> {
                        val body = request.body.readUtf8()
                        val lease = leases.entries.first { body.contains(it.key) }.value
                        MockResponse().setBody("""{"id":"$lease"}""")
                    }
                    request.method == "HEAD" -> {
                        if (path.contains(leases.getValue("rec-2"))) {
                            confirming.countDown()
                            confirmed.await(10, TimeUnit.SECONDS)
                        }
                        MockResponse()
                            .setHeader("X-Hito-Stream-Quality", "high")
                            .setHeader("X-Hito-Stream-Start-Ms", "0")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val store = InMemoryKeyValueStore()
        StreamingQuality.setPreferred(StreamingQuality.HIGH, store, "acct-1")
        val (player, engine) = newPlayer(this, store = store)
        try {
            player.play(listOf(track("rec-1"), track("rec-2")), at = 0, from = "Library")
            awaitState(player, HitoPlayer.State.Playing)
            player.onPositionTick(170.0, 180.0)
            assertTrue(withContext(Dispatchers.IO) { confirming.await(5, TimeUnit.SECONDS) })

            player.next()

            assertEquals("rec-2", player.current?.id)
            assertEquals(HitoPlayer.State.Loading, player.state.value)
            assertNull(engine.currentItemId)
            assertFalse(engine.isPlaying)
        } finally {
            confirmed.countDown()
        }
        awaitState(player, HitoPlayer.State.Playing)
        assertEquals("rec-2", player.current?.id)
        assertTrue(engine.isPlaying)
    }

    @Test
    fun aLoudSongIsTurnedDownOnlyWhileLevellingIsOn() = runTest(UnconfinedTestDispatcher()) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/v1/source-preferences" -> MockResponse()
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    path.endsWith("/playback-sources") -> MockResponse()
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true,"gain_db":-20.0}]""")
                    path == "/api/v1/playback/leases" -> MockResponse()
                        .setBody("""{"id":"77777777-7777-7777-7777-777777777777"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val store = InMemoryKeyValueStore()
        val (player, engine) = newPlayer(this, store = store)
        player.play(listOf(track("rec-1")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)
        assertEquals(1f, engine.lastLevel, 0f)

        VolumeLevelling.setEnabled(true, store, "acct-1")
        player.levelVolume()

        assertEquals(0.1f, engine.lastLevel, 0.0001f)
    }

    @Test
    fun theNextSongIsPreparedBeforeTheCurrentOneEnds() = runTest(UnconfinedTestDispatcher()) {
        val leases = mapOf(
            "rec-1" to "77777777-7777-7777-7777-777777777777",
            "rec-2" to "88888888-8888-8888-8888-888888888888"
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/v1/source-preferences" -> MockResponse()
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    path.endsWith("/playback-sources") -> MockResponse()
                        .setBody("""[{"id":"src-1","label":"Local","provider":"local","ready":true}]""")
                    path == "/api/v1/playback/leases" -> {
                        val body = request.body.readUtf8()
                        val lease = leases.entries.first { body.contains(it.key) }.value
                        MockResponse().setBody("""{"id":"$lease"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val engine = FakePlaybackEngine()
        val (player, _) = newPlayer(this, engine = engine)
        player.play(listOf(track("rec-1"), track("rec-2")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)
        val playing = engine.currentItemId

        withContext(Dispatchers.IO) {
            player.onPositionTick(170.0, 180.0)
            assertTrue(engine.staged.await(5, TimeUnit.SECONDS))
        }

        assertEquals("rec-1", player.current?.id)
        assertTrue(engine.currentItemId === playing)
        assertTrue(engine.items.last().url.toString().contains(leases.getValue("rec-2")))

        val pauses = engine.pauseCalls
        engine.playIntoNextItem()

        assertEquals("rec-2", player.current?.id)
        assertEquals(HitoPlayer.State.Playing, player.state.value)
        assertEquals(pauses, engine.pauseCalls)
        assertEquals(1, engine.items.size)
        assertEquals(0.0, player.positionSec.value, 0.0)
    }

    @Test
    fun stoppingAfterATrackLeavesTheNextOneWaitingUntilPlayIsPressed() = runTest(UnconfinedTestDispatcher()) {
        recordingPaths()
        val (player, engine) = newPlayer(this)
        player.play(listOf(track("rec-1"), track("rec-2")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)
        player.setSleep(SleepTimer.Choice.EndOfTrack)

        player.onItemEnded(engine.currentItemId!!)

        assertEquals("rec-2", player.current?.id)
        assertEquals(HitoPlayer.State.Paused, player.state.value)
        assertTrue(!engine.isPlaying)
        assertNull(player.sleep.value)
        player.toggle()
        awaitState(player, HitoPlayer.State.Playing)
        assertEquals("rec-2", player.current?.id)
    }

    @Test
    fun turningTheTimerOffKeepsTheMusicPlayingAtFullVolume() = runTest(UnconfinedTestDispatcher()) {
        recordingPaths()
        val (player, engine) = newPlayer(this)
        player.play(listOf(track("rec-1"), track("rec-2")), at = 0, from = "Library")
        awaitState(player, HitoPlayer.State.Playing)
        player.setSleep(SleepTimer.Choice.Minutes(15))
        engine.lastFade = 0.4f

        player.setSleep(null)

        assertEquals(1f, engine.lastFade)
        assertTrue(engine.isPlaying)
        assertNull(player.sleep.value)
    }

    @Test
    fun queueOperationsAndAccountIsolationWork() = runTest(UnconfinedTestDispatcher()) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(404)
        }
        val sharedStore = InMemoryKeyValueStore()
        val (playerA, _) = newPlayer(this, account = "serverA|u1", store = sharedStore)
        val (playerB, _) = newPlayer(this, account = "serverB|u2", store = sharedStore)

        val t1 = track("1")
        val t2 = track("2")
        val t3 = track("3")
        playerA.play(listOf(t1, t2), at = 0, from = "Mix")
        playerA.playNext(t3)
        assertEquals(listOf(t3, t2), playerA.queueState.value.upcoming)

        playerA.remove(t3)
        assertNotNull(playerA.removed.value)
        assertEquals(listOf(t2), playerA.queueState.value.upcoming)

        playerA.undoRemove()
        assertNull(playerA.removed.value)
        assertEquals(listOf(t3, t2), playerA.queueState.value.upcoming)

        playerA.cycleRepeat()
        assertEquals(PlayQueue.RepeatMode.LIST, playerA.repeatMode)
        playerA.toggleShuffle()
        assertTrue(playerA.shuffled)

        assertNull(playerB.current)
        assertFalse(playerB.shuffled)
    }
}
