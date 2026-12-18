package app.hito.kit.profile

import app.hito.kit.api.HitoAPI
import app.hito.kit.session.User
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class Device(
    val id: String,
    val name: String,
    val current: Boolean,
    val lastSeen: Instant
)

class Profile(
    private val api: HitoAPI
) {
    @Serializable
    private data class Session(
        val id: String,
        val client: String? = null,
        @SerialName("last_seen_at")
        val lastSeenAt: Long,
        val current: Boolean
    )

    @Serializable
    private data class Rename(
        @SerialName("display_name")
        val displayName: String?
    )

    @Serializable
    private data class SignedOut(val revoked: Int)

    @Serializable
    private data class DeleteAccount(
        val username: String,
        @SerialName("current_password")
        val currentPassword: String
    )

    @Serializable
    private data class ChangePassword(
        @SerialName("current_password")
        val currentPassword: String,
        @SerialName("new_password")
        val newPassword: String
    )

    @Serializable
    private data class Revoked(val revoked: Int)

    sealed class PhotoProblem : Exception() {
        data object TooBig : PhotoProblem()
        data object NotAPicture : PhotoProblem()

        val errorMessage: String
            get() = when (this) {
                TooBig -> "That photo is over 2 MB. Choose a smaller one."
                NotAPicture -> "Hito can use a JPEG, PNG or WebP photo. Choose another one."
            }
    }

    sealed class DeleteAccountProblem : Exception() {
        data object Conflict : DeleteAccountProblem()
        data object WrongPassword : DeleteAccountProblem()
        data object TooManyTries : DeleteAccountProblem()
        data object Locked : DeleteAccountProblem()
        data object Unsupported : DeleteAccountProblem()
    }

    suspend fun devices(): List<Device> =
        api.get<List<Session>>(listOf("api", "v1", "account", "sessions"))
            .sortedWith(
                compareByDescending<Session> { if (it.current) 1 else 0 }
                    .thenByDescending { it.lastSeenAt }
            )
            .map {
                Device(
                    id = it.id,
                    name = it.client ?: "Unknown device",
                    current = it.current,
                    lastSeen = Instant.ofEpochSecond(it.lastSeenAt)
                )
            }

    suspend fun signOutOthers(): Int =
        api.delete<SignedOut>(listOf("api", "v1", "account", "sessions")).revoked

    suspend fun signOut(deviceId: String) {
        api.delete<Unit>(listOf("api", "v1", "account", "sessions", deviceId))
    }

    suspend fun setPhoto(bytes: ByteArray): User =
        try {
            api.upload(listOf("api", "v1", "account", "avatar"), bytes)
        } catch (error: HitoAPI.Problem.Refused) {
            when (error.status) {
                413 -> throw PhotoProblem.TooBig
                422 -> throw PhotoProblem.NotAPicture
                else -> throw error
            }
        }

    suspend fun removePhoto(): User =
        api.delete(listOf("api", "v1", "account", "avatar"))

    suspend fun rename(name: String): User {
        val trimmed = name.trim()
        return api.put(
            listOf("api", "v1", "account", "display-name"),
            Rename(displayName = trimmed.ifEmpty { null })
        )
    }

    suspend fun deleteAccount(username: String, currentPassword: String) {
        try {
            api.deleteNoContent(
                listOf("api", "v1", "account"),
                DeleteAccount(username = username, currentPassword = currentPassword)
            )
        } catch (_: HitoAPI.Problem.Locked) {
            throw DeleteAccountProblem.Locked
        } catch (error: HitoAPI.Problem.Refused) {
            when (error.status) {
                409 -> throw DeleteAccountProblem.Conflict
                422 -> throw DeleteAccountProblem.WrongPassword
                429 -> throw DeleteAccountProblem.TooManyTries
                404, 405 -> throw DeleteAccountProblem.Unsupported
                else -> throw error
            }
        }
    }

    suspend fun changePassword(current: String, new: String): String {
        val result = try {
            api.post<ChangePassword, Revoked>(
                listOf("api", "v1", "account", "password"),
                ChangePassword(currentPassword = current, newPassword = new)
            )
        } catch (error: HitoAPI.Problem.Refused) {
            when (error.status) {
                422 -> throw PasswordChange.Problem.WrongPassword
                429 -> throw PasswordChange.Problem.TooManyTries
                else -> throw error
            }
        }
        if (result.revoked == 0) return "Password changed."
        val noun = if (result.revoked == 1) "device was" else "devices were"
        return "Password changed. ${result.revoked} other $noun signed out."
    }

    companion object {
        fun photoPath(account: String): List<String> =
            listOf("api", "v1", "accounts", account, "avatar")
    }
}

class SourceOrder(
    private val api: HitoAPI
) {
    sealed class Entry {
        data object LocalFiles : Entry()
        data object SavedCopies : Entry()
        data class Provider(val id: String) : Entry()
    }

    data class Order(
        val revision: Int,
        var fallback: Boolean,
        var entries: List<Entry>
    ) {
        fun move(index: Int, byOffset: Int) {
            val target = index + byOffset
            if (index !in entries.indices || target !in entries.indices) return
            val mutable = entries.toMutableList()
            val tmp = mutable[index]
            mutable[index] = mutable[target]
            mutable[target] = tmp
            entries = mutable
        }
    }

    @Serializable
    private data class Wire(
        val revision: Int,
        val fallback: Boolean,
        val entries: List<Item>
    ) {
        @Serializable
        data class Item(
            val kind: String,
            @SerialName("installation_id")
            val installationId: String? = null
        )
    }

    suspend fun load(): Order =
        order(api.get(listOf("api", "v1", "source-preferences")))

    suspend fun save(order: Order): Order {
        val items = order.entries.map { entry ->
            when (entry) {
                Entry.LocalFiles -> Wire.Item(kind = "local_files")
                Entry.SavedCopies -> Wire.Item(kind = "saved_copies")
                is Entry.Provider -> Wire.Item(kind = "provider", installationId = entry.id)
            }
        }
        return order(
            api.put(
                listOf("api", "v1", "source-preferences"),
                Wire(revision = order.revision, fallback = order.fallback, entries = items)
            )
        )
    }

    private fun order(wire: Wire): Order = Order(
        revision = wire.revision,
        fallback = wire.fallback,
        entries = wire.entries.mapNotNull { item ->
            when (item.kind) {
                "local_files" -> Entry.LocalFiles
                "saved_copies" -> Entry.SavedCopies
                "provider" -> item.installationId?.let(Entry::Provider)
                else -> null
            }
        }
    )
}

object PasswordChange {
    sealed class Problem : Exception() {
        data object WrongPassword : Problem()
        data object TooManyTries : Problem()
    }

    private const val MINIMUM: Int = 12

    fun problem(new: String, again: String): String? {
        if (new.length < MINIMUM) return "Use a new password of at least $MINIMUM characters."
        if (new != again) return "The new passwords don't match."
        return null
    }
}
