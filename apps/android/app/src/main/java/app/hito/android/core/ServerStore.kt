package app.hito.android.core

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.hito.kit.api.HitoJson
import app.hito.kit.connection.ServerAddress
import app.hito.kit.plugins.PluginSignIn
import app.hito.kit.session.User
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
data class RecentServer(
    val address: ServerAddress,
    val username: String? = null,
    val userID: String? = null,
    val displayName: String? = null,
    val admin: Boolean? = null,
    val usedEpochMillis: Long
) {
    val id: String
        get() = address.origin
}

interface SecretCipher {
    fun encrypt(plaintext: ByteArray): String
    fun decrypt(encoded: String): ByteArray?
}

class AndroidKeystoreCipher(
    private val alias: String = DEFAULT_KEY_ALIAS
) : SecretCipher {
    override fun encrypt(plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(encoded: String): ByteArray? {
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return null
            val ivSize = combined[0].toInt() and 0xFF
            if (ivSize <= 0 || combined.size <= 1 + ivSize) return null
            val iv = combined.copyOfRange(1, 1 + ivSize)
            val ciphertext = combined.copyOfRange(1 + ivSize, combined.size)
            val key = getExistingKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            null
        }
    }

    private fun getExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE: String = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS: String = "app.hito.android.secrets.v1"
        private const val TRANSFORMATION: String = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS: Int = 128
    }
}

class ServerStore(
    private val preferences: SharedPreferences,
    private val cipher: SecretCipher,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(
        preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        cipher = AndroidKeystoreCipher()
    )

    class SessionNotKept : Exception()

    val recent: List<RecentServer>
        get() {
            val raw = preferences.getString(RECENT_KEY, null) ?: return emptyList()
            return try {
                HitoJson.decodeFromString(ListSerializer(RecentServer.serializer()), raw)
            } catch (_: Exception) {
                emptyList()
            }
        }

    val current: RecentServer?
        get() = recent.firstOrNull()

    fun use(address: ServerAddress, user: User? = null) {
        val currentList = recent
        val previous = currentList.firstOrNull { it.address == address }
        val updated = buildList {
            add(
                RecentServer(
                    address = address,
                    username = user?.username ?: previous?.username,
                    userID = user?.id ?: previous?.userID,
                    displayName = if (user != null) user.displayName else previous?.displayName,
                    admin = user?.admin ?: previous?.admin,
                    usedEpochMillis = clockMillis()
                )
            )
            for (server in currentList) {
                if (server.address != address && size < MAX_RECENT) {
                    add(server)
                }
            }
        }
        save(updated)
    }

    fun forgetAccount(on: ServerAddress) {
        save(
            recent.map { server ->
                if (server.address != on) {
                    server
                } else {
                    RecentServer(
                        address = server.address,
                        username = null,
                        userID = null,
                        displayName = null,
                        admin = null,
                        usedEpochMillis = server.usedEpochMillis
                    )
                }
            }
        )
        forgetToken(on)
    }

    fun forgetDeletedAccount(
        on: ServerAddress,
        userID: String,
        username: String,
        token: String
    ) {
        save(
            recent.map { server ->
                val matches = server.address == on &&
                    (server.userID == userID || (server.userID == null && server.username == username))
                if (!matches) {
                    server
                } else {
                    RecentServer(
                        address = server.address,
                        username = null,
                        userID = null,
                        displayName = null,
                        admin = null,
                        usedEpochMillis = server.usedEpochMillis
                    )
                }
            }
        )
        if (token(on) == token) {
            forgetToken(on)
        }
    }

    fun forget(address: ServerAddress) {
        save(recent.filter { it.address != address })
        forgetToken(address)
        val accepted = acceptedUnencrypted.toMutableSet()
        accepted.remove(address.origin)
        preferences.edit { putStringSet(ACCEPTED_KEY, accepted) }
    }

    fun acceptUnencrypted(address: ServerAddress) {
        val accepted = acceptedUnencrypted.toMutableSet()
        accepted.add(address.origin)
        preferences.edit { putStringSet(ACCEPTED_KEY, accepted) }
    }

    fun needsUnencryptedNotice(address: ServerAddress): Boolean =
        !address.isEncrypted && !acceptedUnencrypted.contains(address.origin)

    fun token(forAddress: ServerAddress): String? {
        val encoded = preferences.getString(sessionKey(forAddress), null) ?: return null
        val bytes = cipher.decrypt(encoded) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    fun saveToken(token: String, forAddress: ServerAddress) {
        val encoded = try {
            cipher.encrypt(token.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            throw SessionNotKept()
        }
        val written = preferences.edit().putString(sessionKey(forAddress), encoded).commit()
        if (!written) {
            throw SessionNotKept()
        }
    }

    fun forgetToken(forAddress: ServerAddress) {
        preferences.edit {
            remove(sessionKey(forAddress))
            remove(signInKey(forAddress))
        }
    }

    fun pendingSignIn(on: ServerAddress): PluginSignIn.Attempt? {
        val encoded = preferences.getString(signInKey(on), null) ?: return null
        val bytes = cipher.decrypt(encoded) ?: return null
        return try {
            HitoJson.decodeFromString(PluginSignIn.Attempt.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    fun keepSignIn(attempt: PluginSignIn.Attempt, on: ServerAddress) {
        try {
            val raw = HitoJson.encodeToString(PluginSignIn.Attempt.serializer(), attempt)
            val encoded = cipher.encrypt(raw.toByteArray(Charsets.UTF_8))
            preferences.edit { putString(signInKey(on), encoded) }
        } catch (_: Exception) {
        }
    }

    fun forgetSignIn(on: ServerAddress) {
        preferences.edit { remove(signInKey(on)) }
    }

    private val acceptedUnencrypted: Set<String>
        get() = preferences.getStringSet(ACCEPTED_KEY, emptySet()) ?: emptySet()

    private fun save(list: List<RecentServer>) {
        val encoded = try {
            HitoJson.encodeToString(ListSerializer(RecentServer.serializer()), list)
        } catch (_: Exception) {
            return
        }
        preferences.edit { putString(RECENT_KEY, encoded) }
    }

    private fun sessionKey(address: ServerAddress): String = "$SERVICE_PREFIX.${address.origin}"

    private fun signInKey(address: ServerAddress): String = "$SIGN_IN_SERVICE_PREFIX.${address.origin}"

    companion object {
        private const val PREFS_NAME: String = "app.hito.server_store"
        private const val RECENT_KEY: String = "servers.recent"
        private const val ACCEPTED_KEY: String = "servers.unencrypted.accepted"
        private const val SERVICE_PREFIX: String = "app.hito.session"
        private const val SIGN_IN_SERVICE_PREFIX: String = "app.hito.plugin-sign-in"
        private const val MAX_RECENT: Int = 5
    }
}
