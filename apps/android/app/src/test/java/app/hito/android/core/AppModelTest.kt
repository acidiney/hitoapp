package app.hito.android.core

import android.content.SharedPreferences
import android.graphics.Bitmap
import app.hito.android.player.HitoPlayer
import app.hito.android.player.PlaybackEngine
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddress
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.connection.ServerConnection
import app.hito.kit.library.Track
import app.hito.kit.playback.InMemoryKeyValueStore
import app.hito.kit.playback.PlaybackInterruption
import app.hito.kit.plugins.PluginSignIn
import app.hito.kit.session.AccountSession
import app.hito.kit.session.User
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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

private class NoopPlaybackEngine : PlaybackEngine {
    override val currentItemId: Any? = null
    override val currentPositionSeconds: Double = 0.0
    override val currentDurationSeconds: Double? = null
    override val isReady: Boolean = false
    override val isPlaying: Boolean = false
    override val playbackRate: Float = 1f

    override fun setListener(listener: PlaybackEngine.Listener?) {}
    override fun prepareItem(url: HttpUrl, headers: Map<String, String>): Any = Any()
    override fun replaceItems(item: Any?) {}
    override fun insertAfterCurrent(item: Any): Boolean = false
    override fun removeItem(item: Any) {}
    override fun advanceToNextItem(expectedItem: Any): Boolean = false
    override fun containsItem(item: Any): Boolean = false
    override fun isItemFailed(item: Any): Boolean = false
    override fun play() {}
    override fun pause() {}
    override fun seekTo(seconds: Double) {}
    override fun setPlaybackSpeed(speed: Float) {}
    override fun activateAudioSession(): Boolean = true
    override fun deactivateAudioSession() {}
    override fun updateNowPlaying(
        track: Track?,
        durationSec: Double,
        positionSec: Double,
        rate: Double,
        artwork: Bitmap?
    ) {}
    override fun release() {}
}

private class TestPrefs : SharedPreferences {
    private val map = HashMap<String, Any?>()
    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = map.containsKey(key)
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val updates = HashMap<String, Any?>()
        private var clear = false
        override fun putString(k: String?, v: String?) = apply { if (k != null) updates[k] = v }
        override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) updates[k] = v?.toSet() }
        override fun putInt(k: String?, v: Int) = apply { if (k != null) updates[k] = v }
        override fun putLong(k: String?, v: Long) = apply { if (k != null) updates[k] = v }
        override fun putFloat(k: String?, v: Float) = apply { if (k != null) updates[k] = v }
        override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) updates[k] = v }
        override fun remove(k: String?) = apply { if (k != null) updates[k] = null }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean {
            if (clear) map.clear()
            for ((k, v) in updates) {
                if (v == null) map.remove(k) else map[k] = v
            }
            return true
        }
        override fun apply() {
            commit()
        }
    }
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
}

private class PassthroughCipher : SecretCipher {
    override fun encrypt(plaintext: ByteArray): String = plaintext.toString(Charsets.UTF_8)
    override fun decrypt(encoded: String): ByteArray? = encoded.toByteArray(Charsets.UTF_8)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppModelTest {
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

    private fun newModel(
        scope: TestScope,
        store: ServerStore = ServerStore(TestPrefs(), PassthroughCipher())
    ): Pair<AppModel, ServerStore> {
        val kv = InMemoryKeyValueStore()
        val model = AppModel(
            store = store,
            keyValueStore = kv,
            playerFactory = { api, accountId, cache, storeKv ->
                HitoPlayer(
                    api = api,
                    account = accountId,
                    artworkCache = cache,
                    store = storeKv,
                    engine = NoopPlaybackEngine(),
                    scope = scope.backgroundScope
                )
            },
            connection = ServerConnection(),
            account = AccountSession(),
            scope = scope.backgroundScope
        )
        return model to store
    }

    @Test
    fun openWithoutServersTransitionsToChoose() = runTest(UnconfinedTestDispatcher()) {
        val (model, _) = newModel(this)
        model.open()
        assertEquals(AppModel.Step.Choose, model.step.value)
    }

    @Test
    fun findSignInLockUnlockAndDeleteLifecycle() = runTest(UnconfinedTestDispatcher()) {
        var locked = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/health" -> MockResponse().setResponseCode(200)
                        .setBody("""{"ready":true,"version":"1.0.0","api_level":1,"min_client_api_level":1}""")
                    "/api/v1/setup" -> MockResponse().setResponseCode(200)
                        .setBody("""{"needs_setup":false}""")
                    "/api/v1/login" -> MockResponse().setResponseCode(200)
                        .setBody("""{"token":"sess-1","user":{"id":"u-1","username":"listener","admin":false,"display_name":"Listener"}}""")
                    "/api/v1/account/activity" -> if (locked) {
                        MockResponse().setResponseCode(423)
                    } else {
                        MockResponse().setResponseCode(200).setBody("""{"pin_enabled":true,"idle_minutes":5,"locked":false}""")
                    }
                    "/api/v1/account/unlock" -> {
                        val body = request.body.readUtf8()
                        if (body.contains("1234")) {
                            locked = false
                            MockResponse().setResponseCode(200).setBody("""{"pin_enabled":true,"idle_minutes":5,"locked":false}""")
                        } else {
                            MockResponse().setResponseCode(422)
                        }
                    }
                    "/api/v1/me" -> MockResponse().setResponseCode(200)
                        .setBody("""{"id":"u-1","username":"listener","admin":false,"display_name":"Listener"}""")
                    "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (model, store) = newModel(this)
        val addressUrl = server.url("/").toString().trimEnd('/')
        val parsed = ServerAddressInput.parse(addressUrl)
        model.find(parsed)

        val unencrypted = model.step.value as AppModel.Step.Unencrypted
        model.connectAnyway(unencrypted.found)
        val signInStep = model.step.value as AppModel.Step.SignIn
        assertEquals(ServerAddress(addressUrl), signInStep.address)

        model.signIn(signInStep.address, username = "listener", password = "very-long-passphrase")
        val signedIn = model.step.value as AppModel.Step.SignedIn
        assertEquals("u-1", signedIn.user.id)
        assertNotNull(model.api.value)
        assertNotNull(model.player.value)

        val attempt = PluginSignIn.Attempt(
            id = "att-1",
            connection = "conn-1",
            expires = Instant.ofEpochSecond(999999L),
            verifier = PluginSignIn.Verifier("ver-1")
        )
        model.keep(attempt)
        model.handleDeepLink("hito://plugin-authorization/return?attempt=att-1&return=sec-42")
        assertEquals("sec-42", model.pendingSignIn?.returnSecret)
        assertNotNull(model.pluginReturnEvent.value)
        model.consumePluginReturn()
        assertNull(model.pluginReturnEvent.value)

        locked = true
        model.checkLock()
        assertTrue(model.step.value is AppModel.Step.Locked)
        assertNull(model.api.value)
        assertNull(model.player.value)

        assertFalse(model.unlock("9999"))
        assertTrue(model.unlock("1234"))
        assertTrue(model.step.value is AppModel.Step.SignedIn)

        val context = model.accountDeletionContext()
        assertNotNull(context)
        assertTrue(model.isCurrent(context!!))
        model.deleteCompleted(context)
        val afterDelete = model.step.value as AppModel.Step.SignIn
        assertEquals("Your account was deleted.", afterDelete.reason)
        assertNull(store.token(signInStep.address))
    }

    @Test
    fun handleSignedOutAndNoAnswer() = runTest(UnconfinedTestDispatcher()) {
        val store = ServerStore(TestPrefs(), PassthroughCipher())
        val address = ServerAddress("https://hito.example")
        val user = User(id = "u-1", username = "listener", admin = false)
        store.saveToken("tok-1", address)
        store.use(address, user)

        val (model, _) = newModel(this, store)
        assertFalse(model.serverUnreachable.value)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/v1/login" -> MockResponse().setResponseCode(200)
                        .setBody("""{"token":"tok-2","user":{"id":"u-1","username":"listener","admin":false}}""")
                    "/api/v1/source-preferences" -> MockResponse().setResponseCode(200)
                        .setBody("""{"revision":1,"fallback":true,"entries":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val liveAddress = ServerAddress(server.url("/").toString().trimEnd('/'))
        model.signIn(liveAddress, "listener", "password-123456")
        assertTrue(model.step.value is AppModel.Step.SignedIn)

        model.handle(HitoAPI.Problem.NoAnswer)
        assertTrue(model.serverUnreachable.value)

        model.handle(HitoAPI.Problem.SignedOut)
        val signIn = model.step.value as AppModel.Step.SignIn
        assertEquals("Your session ended. Sign in again.", signIn.reason)
    }
}
