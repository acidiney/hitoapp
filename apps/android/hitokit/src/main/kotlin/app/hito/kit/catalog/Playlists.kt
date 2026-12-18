package app.hito.kit.catalog

import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Likes
import app.hito.kit.library.Track
import app.hito.kit.plugins.PluginConnection
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val kind: Kind
) {
    @Serializable
    enum class Kind {
        @SerialName("local") LOCAL,
        @SerialName("followed") FOLLOWED
    }

    val artworkPath: List<String>
        get() = listOf("api", "v1", "playlists", id, "artwork")
}

data class PlaylistDetail(
    val playlist: Playlist,
    val origin: String,
    val tracks: List<Track>,
    val entries: List<PlaylistDraft.Slot> = emptyList(),
    val copied: Boolean = false
) {
    sealed interface Cover {
        data object PlaylistCover : Cover
        data class TrackCover(val trackId: String) : Cover
        data class Mosaic(val trackIds: List<String>) : Cover
    }

    val ready: Int
        get() = tracks.count { it.isPlayable }

    val cover: Cover
        get() {
            if (copied) return Cover.PlaylistCover
            val seen = mutableSetOf<String>()
            val picked = mutableListOf<String>()
            for (track in tracks) {
                if (seen.add(track.releaseId ?: track.id)) {
                    picked.add(track.id)
                    if (picked.size == 4) return Cover.Mosaic(picked)
                }
            }
            return picked.firstOrNull()?.let { Cover.TrackCover(it) } ?: Cover.PlaylistCover
        }
}

enum class FollowInterval(val rawValue: String) {
    HOURLY("hourly"),
    DAILY("daily");

    val label: String
        get() = when (this) {
            HOURLY -> "Every hour"
            DAILY -> "Every day"
        }
}

sealed interface PlaylistMode {
    data object Copy : PlaylistMode
    data class Follow(val interval: FollowInterval) : PlaylistMode
}

object PlaylistLink {
    class Problem : Exception() {
        override fun equals(other: Any?): Boolean = other is Problem

        override fun hashCode(): Int = javaClass.hashCode()
    }

    internal val hosts: Map<String, String> = mapOf(
        "open.spotify.com" to "spotify",
        "play.spotify.com" to "spotify",
        "music.youtube.com" to "youtube",
        "www.youtube.com" to "youtube",
        "youtube.com" to "youtube",
        "m.youtube.com" to "youtube",
        "youtu.be" to "youtube",
        "jamendo.com" to "jamendo",
        "www.jamendo.com" to "jamendo"
    )

    internal fun keyword(reference: String): String? {
        val text = reference.trim().lowercase()
        if (text.startsWith("spotify:")) return "spotify"
        val candidate = if ("://" in text) text else "https://$text"
        val host = candidate.toHttpUrlOrNull()?.host ?: return null
        return hosts[host]
    }

    fun looksLikePlaylist(reference: String): Boolean {
        val text = reference.trim()
        if (text.length < 8 || text.any { it.isWhitespace() } || keyword(text) == null) return false
        val lower = text.lowercase()
        return "playlist" in lower || "list=" in lower || lower.startsWith("spotify:")
    }

    fun service(of: String): String? =
        keyword(of)?.replaceFirstChar { it.uppercase() }

    fun connection(forReference: String, among: List<PluginConnection>): PluginConnection? {
        val able = among.filter { "playlists" in it.capabilities }
        val key = keyword(forReference)
        val matches = if (key != null) {
            able.filter { key in it.name.lowercase() }
        } else {
            emptyList()
        }
        if (matches.size == 1) return matches[0]
        return if (able.size == 1 && matches.isEmpty()) able[0] else null
    }

    fun problem(error: Throwable, service: String, following: Boolean): String {
        if (error is HitoAPI.Problem.CredentialsRequired) {
            return "The $service connection needs its credentials updated. Open Plugins to sign in again. Nothing was saved."
        }
        val status = when (error) {
            is HitoAPI.Problem.Refused -> error.status
            is HitoAPI.Problem.Unexpected -> error.status
            else -> null
        }
        return when (status) {
            null -> "Hito didn't get an answer. Trying again won't import it twice."
            401, 403 -> "$service refused. Its connection may need your review. Nothing was saved."
            404 -> "$service didn't return this playlist. It may be private, a personal mix, or deleted. Nothing was saved."
            429 -> if (following) {
                "Hito can't follow more playlists right now. You can still copy this one."
            } else {
                "Hito can't import more playlists right now. Try again later."
            }
            502, 503, 504 -> "The $service plugin is busy. Nothing was saved. Try again in a moment."
            else -> "Hito couldn't import this playlist. Check the link and try again."
        }
    }
}

class Playlists(internal val api: HitoAPI) {
    @Serializable
    internal data class Attribution(val label: String)

    @Serializable
    internal data class Origin(val attribution: Attribution)

    @Serializable
    internal data class Entry(
        @SerialName("entry_id") val entryId: String,
        val position: Int,
        @SerialName("recording_id") val recordingId: String? = null,
        val title: String,
        val artist: String,
        val album: String? = null,
        @SerialName("release_id") val releaseId: String? = null,
        @SerialName("duration_ms") val durationMs: Int,
        val available: Boolean,
        @SerialName("plays_from_services") val playsFromServices: Boolean,
        val liked: Boolean,
        @SerialName("artist_id") val artistId: String? = null,
        @SerialName("credited_artists") val credits: List<Track.Credit>? = null
    ) {
        val track: Track
            get() = Track(
                id = recordingId ?: "${Track.UNLINKED}$entryId",
                title = title,
                artist = artist,
                album = album,
                releaseId = releaseId,
                durationMs = durationMs,
                available = recordingId != null && available,
                playsFromServices = recordingId != null && playsFromServices,
                liked = liked,
                artistId = artistId,
                credits = credits
            )
    }

    @Serializable
    internal data class Detail(
        val playlist: Playlist,
        val entries: List<Entry>,
        val origin: Origin? = null
    )

    data class Unready(
        val playlist: Playlist,
        val unready: Int
    )

    @Serializable
    internal data class Add(
        @SerialName("request_id") val requestId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        @SerialName("playlist_reference") val playlistReference: String,
        val interval: String? = null
    )

    @Serializable
    internal data class Receipt(
        @SerialName("request_id") val requestId: String,
        @SerialName("playlist_id") val playlistId: String
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class Insert(
        @SerialName("playlist_id") val playlistId: String,
        @SerialName("entry_id") val entryId: String,
        @SerialName("recording_id") val recordingId: String,
        val position: Int,
        @EncodeDefault val kind: String = "entry_insert"
    )

    @Serializable
    internal data class Change(
        val id: String,
        val action: Insert
    )

    @Serializable
    internal data class Changes(
        @SerialName("device_id") val deviceId: String,
        val operations: List<Change>
    )

    suspend fun list(): List<Playlist> =
        api.get(listOf("api", "v1", "playlists"))

    suspend fun detail(id: String): PlaylistDetail {
        val detail = api.get<Detail>(listOf("api", "v1", "playlists", id))
        val source = detail.origin?.attribution?.label
        val origin = when (detail.playlist.kind) {
            Playlist.Kind.FOLLOWED -> "Followed from ${source ?: "a provider"}"
            Playlist.Kind.LOCAL -> if (source != null) {
                "A copy of $source, yours to edit"
            } else {
                "Your playlist"
            }
        }
        return PlaylistDetail(
            playlist = detail.playlist,
            origin = origin,
            tracks = detail.entries.map { it.track },
            entries = detail.entries.map { PlaylistDraft.Slot(id = it.entryId, position = it.position) },
            copied = detail.playlist.kind == Playlist.Kind.LOCAL && source != null
        )
    }

    suspend fun leastReady(playlists: List<Playlist>, checking: Int): Unready? {
        var worst: Unready? = null
        for (playlist in playlists.take(checking)) {
            val detail = try {
                detail(playlist.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                continue
            }
            val unready = detail.tracks.size - detail.ready
            if (unready > 0 && unready > (worst?.unready ?: 0)) {
                worst = Unready(playlist = playlist, unready = unready)
            }
        }
        return worst
    }

    suspend fun add(
        reference: String,
        from: PluginConnection,
        asMode: PlaylistMode,
        request: UUID = UUID.randomUUID()
    ): String {
        val id = request.toString().lowercase()
        val (path, interval) = when (asMode) {
            is PlaylistMode.Copy -> "import" to null
            is PlaylistMode.Follow -> "follow" to asMode.interval.rawValue
        }
        val body = Add(
            requestId = id,
            installationRevision = from.revision,
            playlistReference = reference.trim(),
            interval = interval
        )
        val receipt = api.post<Add, Receipt>(listOf("api", "v1", "plugins", from.id, "playlists", path), body)
        if (receipt.requestId.lowercase() != id) throw PlaylistLink.Problem()
        return receipt.playlistId
    }

    suspend fun insert(recordings: List<String>, into: String, device: String, from: Int) {
        val changes = recordings.mapIndexed { index, recording ->
            Change(
                id = UUID.randomUUID().toString().lowercase(),
                action = Insert(
                    playlistId = into,
                    entryId = UUID.randomUUID().toString().lowercase(),
                    recordingId = recording,
                    position = from + index
                )
            )
        }
        val receipt = api.post<Changes, Likes.Receipt>(
            listOf("api", "v1", "sync"),
            Changes(deviceId = device, operations = changes)
        )
        val acknowledged = receipt.acknowledged.map { it.lowercase() }.toSet()
        if (!changes.all { it.id in acknowledged }) {
            throw Likes.Problem.NotAcknowledged
        }
    }
}
