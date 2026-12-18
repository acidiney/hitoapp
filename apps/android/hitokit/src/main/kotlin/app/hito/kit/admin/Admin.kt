package app.hito.kit.admin

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class ServerAccount(
    val id: String,
    val username: String,
    val displayName: String?,
    val admin: Boolean,
    val lastActive: Instant?,
    var avatarVersion: String? = null
) {
    val name: String
        get() = displayName ?: username

    fun hint(now: Instant = Instant.now()): String {
        val role = if (admin) "Administrator" else "Member"
        val activity = if (lastActive != null) {
            val elapsedSeconds = Duration.between(lastActive, now).seconds
            if (elapsedSeconds < 60) {
                "active now"
            } else {
                "active ${formatRelative(elapsedSeconds)}"
            }
        } else {
            "no open sessions"
        }
        val identity = if (displayName == null) "" else "$username · "
        return "$identity$role · $activity"
    }

    private fun formatRelative(seconds: Long): String {
        val minutes = seconds / 60
        if (minutes < 60) return "$minutes ${if (minutes == 1L) "minute" else "minutes"} ago"
        val hours = minutes / 60
        if (hours < 24) return "$hours ${if (hours == 1L) "hour" else "hours"} ago"
        val days = hours / 24
        if (days < 30) return "$days ${if (days == 1L) "day" else "days"} ago"
        val months = days / 30
        if (months < 12) return "$months ${if (months == 1L) "month" else "months"} ago"
        val years = days / 365
        return "$years ${if (years == 1L) "year" else "years"} ago"
    }
}

data class ServerLibrary(
    val id: String,
    val name: String,
    val personal: Boolean
)

data class MusicFolder(
    val id: String,
    val name: String,
    val revision: Int,
    val available: Boolean,
    val scanning: Int?
) {
    val status: String
        get() {
            val reach = if (available) "read-only" else "can't be reached"
            return if (scanning != null) "$reach · scanning $scanning%" else reach
        }
}

data class DirectoryPlace(
    val directoryId: String,
    val components: List<String>
)

data class ServerDirectory(
    val name: String,
    val place: DirectoryPlace
) {
    val id: String
        get() = (listOf(place.directoryId) + place.components).joinToString("/")
}

data class SharedCorrectionPage(
    val items: List<SharedCorrection>,
    val total: Int,
    val offset: Int,
    val limit: Int
)

@Serializable
data class SharedCorrection(
    val id: String,
    val kind: Kind,
    val recordings: Int,
    val retired: Int,
    val applied: Boolean,
    val revision: Int
) {
    @Serializable
    enum class Kind {
        @SerialName("unlink")
        UNLINK,
        @SerialName("split")
        SPLIT
    }

    val title: String
        get() {
            val verb = if (kind == Kind.UNLINK) "Unlink" else "Split"
            val noun = if (recordings == 1) "recording" else "recordings"
            return "$verb · $recordings $noun"
        }

    val detail: String?
        get() = if (retired > 0) {
            val verb = if (retired == 1) "matches" else "match"
            "$retired no longer $verb the file tags"
        } else {
            null
        }

    val status: String
        get() = if (applied) "Applied" else "Withdrawn"
}

class Admin(
    private val api: HitoAPI
) {
    @Serializable
    private data class Account(
        val id: String,
        val username: String,
        @SerialName("display_name")
        val displayName: String? = null,
        val admin: Boolean,
        @SerialName("last_active_at")
        val lastActiveAt: Long? = null,
        @SerialName("avatar_version")
        val avatarVersion: String? = null
    )

    @Serializable
    private data class Credentials(
        val username: String,
        val password: String
    )

    @Serializable
    private data class Confirm(val username: String)

    @Serializable
    private data class Revision(val revision: Int)

    @Serializable
    private data class Library(
        val id: String,
        val name: String,
        val personal: Boolean? = null
    )

    @Serializable
    private data class Job(
        val state: String,
        val progress: Int
    )

    @Serializable
    private data class Folder(
        val id: String,
        val name: String,
        val revision: Int,
        val available: Boolean,
        @SerialName("latest_job")
        val latestJob: Job? = null
    )

    @Serializable
    private data class Removal(
        val removed: Int,
        @SerialName("kept_referenced")
        val keptReferenced: Int,
        val more: Boolean
    )

    @Serializable
    private data class Ref(
        @SerialName("directory_id")
        val directoryId: String,
        val components: List<String>? = null
    ) {
        val place: DirectoryPlace
            get() = DirectoryPlace(directoryId = directoryId, components = components.orEmpty())
    }

    @Serializable
    private data class Shared(
        val id: String,
        val name: String,
        val available: Boolean
    )

    @Serializable
    private data class Browse(val directory: Ref)

    @Serializable
    private data class Entry(
        val name: String,
        val directory: Ref
    )

    @Serializable
    private data class Page(val directories: List<Entry>)

    @Serializable
    private data class Connect(val directory: Ref)

    @Serializable
    private data class CorrectionPage(
        val items: List<SharedCorrection>,
        val total: Int,
        val offset: Int,
        val limit: Int
    )

    @Serializable
    private data class Undo(
        @SerialName("request_id")
        val requestId: String,
        @SerialName("expected_revision")
        val expectedRevision: Int
    )

    @Serializable
    private data class UndoReceipt(val applied: Boolean)

    suspend fun accounts(): List<ServerAccount> =
        api.get<List<Account>>(listOf("api", "v1", "users")).map {
            ServerAccount(
                id = it.id,
                username = it.username,
                displayName = it.displayName,
                admin = it.admin,
                lastActive = it.lastActiveAt?.let(Instant::ofEpochSecond),
                avatarVersion = it.avatarVersion
            )
        }

    suspend fun createAccount(username: String, password: String) {
        api.post<Credentials, Unit>(
            listOf("api", "v1", "users"),
            Credentials(username = username.trim(), password = password)
        )
    }

    suspend fun deleteAccount(id: String, username: String) {
        api.delete<Confirm, Unit>(
            listOf("api", "v1", "users", id),
            Confirm(username = username)
        )
    }

    suspend fun setAccess(library: String, account: String, to: Boolean) {
        val path = listOf("api", "v1", "libraries", library, "members", account)
        if (to) {
            api.putEmpty<Unit>(path)
        } else {
            api.delete<Unit>(path)
        }
    }

    suspend fun libraries(): List<ServerLibrary> =
        api.get<List<Library>>(listOf("api", "v1", "libraries")).map {
            ServerLibrary(id = it.id, name = it.name, personal = it.personal ?: false)
        }

    suspend fun folders(library: String): List<MusicFolder> =
        api.get<List<Folder>>(listOf("api", "v1", "libraries", library, "folders")).map { folder ->
            val running = folder.latestJob?.let { job ->
                if (job.state == "queued" || job.state == "running") job.progress else null
            }
            MusicFolder(
                id = folder.id,
                name = folder.name,
                revision = folder.revision,
                available = folder.available,
                scanning = running
            )
        }

    suspend fun scan(folder: String) {
        api.postEmpty<Unit>(listOf("api", "v1", "folders", folder, "scan"))
    }

    suspend fun scanAll(library: String) {
        api.postEmpty<Unit>(listOf("api", "v1", "libraries", library, "scan"))
    }

    suspend fun removeFolder(id: String, revision: Int) {
        api.delete<Revision, Unit>(listOf("api", "v1", "folders", id), Revision(revision))
    }

    suspend fun removeMissing(library: String): String {
        val result = api.delete<Removal>(listOf("api", "v1", "libraries", library, "missing-recordings"))
        if (result.removed == 0 && result.keptReferenced == 0) {
            return "No tracks with missing files."
        }
        val parts = mutableListOf(
            "Removed ${result.removed} ${if (result.removed == 1) "track" else "tracks"}."
        )
        if (result.keptReferenced == 1) {
            parts.add("1 stays because it's in a playlist, liked or downloaded.")
        } else if (result.keptReferenced > 1) {
            parts.add("${result.keptReferenced} stay because they're in playlists, liked or downloaded.")
        }
        if (result.more) {
            parts.add("More are left. Run it again.")
        }
        return parts.joinToString(" ")
    }

    suspend fun sharedDirectories(): List<ServerDirectory> =
        api.get<List<Shared>>(listOf("api", "v1", "storage", "directories"))
            .filter { it.available }
            .map {
                ServerDirectory(
                    name = it.name,
                    place = DirectoryPlace(directoryId = it.id, components = emptyList())
                )
            }

    suspend fun browse(place: DirectoryPlace): List<ServerDirectory> =
        api.post<Browse, Page>(
            listOf("api", "v1", "storage", "browse"),
            Browse(directory = Ref(directoryId = place.directoryId, components = place.components))
        ).directories.map {
            ServerDirectory(name = it.name, place = it.directory.place)
        }

    suspend fun addFolder(place: DirectoryPlace, to: String) {
        api.post<Connect, Unit>(
            listOf("api", "v1", "libraries", to, "folders"),
            Connect(directory = Ref(directoryId = place.directoryId, components = place.components))
        )
    }

    suspend fun sharedCorrections(offset: Int): SharedCorrectionPage {
        val page = api.get<CorrectionPage>(
            listOf("api", "v1", "artist-corrections"),
            query = listOf(
                QueryParam("offset", offset.toString()),
                QueryParam("limit", "25")
            )
        )
        return SharedCorrectionPage(
            items = page.items,
            total = page.total,
            offset = page.offset,
            limit = page.limit
        )
    }

    suspend fun toggle(correction: SharedCorrection, request: UUID): String {
        val receipt = api.post<Undo, UndoReceipt>(
            listOf("api", "v1", "artist-corrections", correction.id, "undo"),
            Undo(
                requestId = request.toString(),
                expectedRevision = correction.revision
            )
        )
        return if (receipt.applied) {
            "The shared correction was restored."
        } else {
            "The shared correction was withdrawn."
        }
    }
}
