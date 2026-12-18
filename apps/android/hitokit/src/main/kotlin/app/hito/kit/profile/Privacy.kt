package app.hito.kit.profile

import app.hito.kit.api.HitoAPI
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class PrivacySettings(
    var pinEnabled: Boolean,
    var idleMinutes: Int,
    var history: Boolean,
    var artistLookup: Boolean,
    var artwork: Boolean,
    var automaticServiceSearch: Boolean? = null
)

class Privacy(
    private val api: HitoAPI
) {
    enum class Lookup(val rawValue: String) {
        ARTIST_LOOKUP("automatic_artist_lookup"),
        ARTWORK("automatic_artwork"),
        SERVICE_SEARCH("automatic_service_search")
    }

    data class LockState(
        val pinEnabled: Boolean,
        val idleMinutes: Int
    )

    @Serializable
    data class Lookups(
        @SerialName("automatic_artist_lookup")
        val artistLookup: Boolean,
        @SerialName("automatic_artwork")
        val artwork: Boolean,
        @SerialName("automatic_service_search")
        val automaticServiceSearch: Boolean? = null
    )

    @Serializable
    private data class Lock(
        @SerialName("pin_enabled")
        val pinEnabled: Boolean,
        @SerialName("idle_minutes")
        val idleMinutes: Int
    )

    @Serializable
    private data class SetLock(
        val pin: String?,
        @SerialName("idle_minutes")
        val idleMinutes: Int,
        val password: String
    )

    @Serializable
    private data class History(val enabled: Boolean)

    @Serializable
    private class EmptyBody

    @Serializable
    private data class RemovePin(val password: String)

    @Serializable
    private data class Locked(val locked: Boolean)

    suspend fun load(): PrivacySettings = coroutineScope {
        val lockDeferred = async { api.get<Lock>(listOf("api", "v1", "account", "lock")) }
        val historyDeferred = async { api.get<History>(listOf("api", "v1", "history", "preferences")) }
        val lookupsDeferred = async { api.get<Lookups>(listOf("api", "v1", "metadata", "settings")) }
        val pin = lockDeferred.await()
        val saved = historyDeferred.await()
        val automatic = lookupsDeferred.await()
        PrivacySettings(
            pinEnabled = pin.pinEnabled,
            idleMinutes = pin.idleMinutes,
            history = saved.enabled,
            artistLookup = automatic.artistLookup,
            artwork = automatic.artwork,
            automaticServiceSearch = automatic.automaticServiceSearch
        )
    }

    suspend fun saveLock(pin: String?, idleMinutes: Int, password: String): LockState {
        val lock = api.put<SetLock, Lock>(
            listOf("api", "v1", "account", "pin"),
            SetLock(pin = pin, idleMinutes = idleMinutes, password = password)
        )
        return LockState(pinEnabled = lock.pinEnabled, idleMinutes = lock.idleMinutes)
    }

    suspend fun removePin(password: String): LockState {
        val lock = api.post<RemovePin, Lock>(
            listOf("api", "v1", "account", "pin", "remove"),
            RemovePin(password = password)
        )
        return LockState(pinEnabled = lock.pinEnabled, idleMinutes = lock.idleMinutes)
    }

    suspend fun lockNow(): Boolean =
        api.post<EmptyBody, Locked>(listOf("api", "v1", "account", "lock"), EmptyBody()).locked

    suspend fun saveHistory(enabled: Boolean): Boolean =
        api.put<History, History>(listOf("api", "v1", "history", "preferences"), History(enabled)).enabled

    suspend fun deleteHistory() {
        api.delete<Unit>(listOf("api", "v1", "history"))
    }

    suspend fun saveLookup(lookup: Lookup, on: Boolean): Lookups =
        api.put(listOf("api", "v1", "metadata", "automation"), mapOf(lookup.rawValue to on))

    companion object {
        val IDLE_CHOICES: List<Int> = listOf(0, 5, 15, 60)
    }
}
