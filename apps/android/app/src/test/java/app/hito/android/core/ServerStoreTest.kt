package app.hito.android.core

import android.content.SharedPreferences
import app.hito.kit.connection.ServerAddress
import app.hito.kit.plugins.PluginSignIn
import app.hito.kit.session.User
import java.time.Instant
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySharedPreferences : SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(data)

    override fun getString(key: String?, defValue: String?): String? =
        (data[key] as? String) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (data[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue

    override fun contains(key: String?): Boolean = data.containsKey(key)

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
            if (key != null) pending[key] = values?.toSet()
            return this
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }

        override fun remove(key: String?): SharedPreferences.Editor {
            if (key != null) pending[key] = REMOVE_SENTINEL
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            clearAll = true
            return this
        }

        override fun commit(): Boolean {
            if (clearAll) data.clear()
            for ((key, value) in pending) {
                if (value === REMOVE_SENTINEL || value == null) {
                    data.remove(key)
                } else {
                    data[key] = value
                }
            }
            return true
        }

        override fun apply() {
            commit()
        }
    }

    private companion object {
        val REMOVE_SENTINEL = Any()
    }
}

private class TestSecretCipher : SecretCipher {
    override fun encrypt(plaintext: ByteArray): String =
        "enc:" + Base64.getEncoder().encodeToString(plaintext)

    override fun decrypt(encoded: String): ByteArray? {
        if (!encoded.startsWith("enc:")) return null
        return runCatching { Base64.getDecoder().decode(encoded.removePrefix("enc:")) }.getOrNull()
    }
}

class ServerStoreTest {
    private fun createStore(clock: () -> Long = { 1_000L }): ServerStore =
        ServerStore(
            preferences = InMemorySharedPreferences(),
            cipher = TestSecretCipher(),
            clockMillis = clock
        )

    @Test
    fun recentServersCapAtFiveAndPromoteMostRecent() {
        var now = 100L
        val store = createStore { now++ }
        for (i in 1..6) {
            store.use(ServerAddress("https://server$i.example"))
        }
        val list = store.recent
        assertEquals(5, list.size)
        assertEquals("https://server6.example", list.first().id)
        assertFalse(list.any { it.id == "https://server1.example" })

        store.use(
            ServerAddress("https://server3.example"),
            user = User(id = "u3", username = "alice", admin = false, displayName = "Alice")
        )
        assertEquals("https://server3.example", store.current?.id)
        assertEquals("alice", store.current?.username)
        assertEquals("Alice", store.current?.displayName)
    }

    @Test
    fun tokensAndPluginSignInAreIsolatedPerOrigin() {
        val store = createStore()
        val serverA = ServerAddress("https://a.example")
        val serverB = ServerAddress("https://b.example")

        store.saveToken("tok-a", serverA)
        store.saveToken("tok-b", serverB)
        assertEquals("tok-a", store.token(serverA))
        assertEquals("tok-b", store.token(serverB))

        val attempt = PluginSignIn.Attempt(
            id = "attempt-1",
            connection = "conn-1",
            expires = Instant.ofEpochSecond(9999L),
            verifier = PluginSignIn.Verifier("verifier-value")
        )
        store.keepSignIn(attempt, on = serverA)
        assertEquals(attempt, store.pendingSignIn(serverA))
        assertNull(store.pendingSignIn(serverB))

        store.forgetToken(serverA)
        assertNull(store.token(serverA))
        assertNull(store.pendingSignIn(serverA))
        assertEquals("tok-b", store.token(serverB))
    }

    @Test
    fun forgetDeletedAccountOnlyClearsMatchingUserAndToken() {
        val store = createStore()
        val addr = ServerAddress("https://hito.example")
        val user = User(id = "u1", username = "bob", admin = true, displayName = "Bob")
        store.use(addr, user)
        store.saveToken("token-2", addr)

        store.forgetDeletedAccount(on = addr, userID = "u2", username = "other", token = "token-1")
        assertEquals("bob", store.current?.username)
        assertEquals("token-2", store.token(addr))

        store.forgetDeletedAccount(on = addr, userID = "u1", username = "bob", token = "token-1")
        assertNull(store.current?.username)
        assertEquals("token-2", store.token(addr))

        store.use(addr, user)
        store.forgetDeletedAccount(on = addr, userID = "u1", username = "bob", token = "token-2")
        assertNull(store.current?.username)
        assertNull(store.token(addr))
    }

    @Test
    fun unencryptedNoticeOnlyAppliesToHttpUntilAccepted() {
        val store = createStore()
        val https = ServerAddress("https://secure.example")
        val http = ServerAddress("http://lan.example:8080")

        assertFalse(store.needsUnencryptedNotice(https))
        assertTrue(store.needsUnencryptedNotice(http))

        store.acceptUnencrypted(http)
        assertFalse(store.needsUnencryptedNotice(http))

        store.forget(http)
        assertTrue(store.needsUnencryptedNotice(http))
        assertNotNull(store.recent)
    }
}
