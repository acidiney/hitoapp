package app.hito.kit.playback

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class InMemoryKeyValueStore : KeyValueStore {
    private val values = ConcurrentHashMap<String, String>()

    override fun getString(key: String): String? = values[key]

    override fun putString(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }
}

class AccountPlaybackStorage(
    private val store: KeyValueStore,
    account: String
) {
    data class LeaseRotation(
        val previousClient: String?,
        val previousLease: String?,
        val client: String
    )

    private val deviceKey: String
    private val leaseClientKey: String
    private val leaseKey: String

    val device: String

    val leaseClient: String?
        get() = store.getString(leaseClientKey)

    var lease: String?
        get() = store.getString(leaseKey)
        set(value) {
            if (value != null) {
                store.putString(leaseKey, value)
            } else {
                store.remove(leaseKey)
            }
        }

    init {
        val prefix = "app.hito.playback.v1.$account"
        deviceKey = "$prefix.device"
        leaseClientKey = "$prefix.lease-client"
        leaseKey = "$prefix.lease"
        for (key in listOf("app.hito.device", "app.hito.lease-client", "app.hito.lease")) {
            store.remove(key)
        }
        val stored = store.getString(deviceKey)
        if (stored != null && isValidUuid(stored)) {
            device = stored
        } else {
            val created = UUID.randomUUID().toString().lowercase()
            store.putString(deviceKey, created)
            device = created
        }
    }

    fun rotateLeaseClient(): LeaseRotation {
        val previousClient = store.getString(leaseClientKey)
        val previousLease = store.getString(leaseKey)
        store.remove(leaseKey)
        val client = "android-${UUID.randomUUID().toString().lowercase()}"
        store.putString(leaseClientKey, client)
        return LeaseRotation(
            previousClient = previousClient,
            previousLease = previousLease,
            client = client
        )
    }

    fun clearAfterStopping() {
        store.remove(deviceKey)
        store.remove(leaseClientKey)
        store.remove(leaseKey)
    }

    companion object {
        private val UUID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        fun isValidUuid(value: String): Boolean = UUID_PATTERN.matches(value)
    }
}
