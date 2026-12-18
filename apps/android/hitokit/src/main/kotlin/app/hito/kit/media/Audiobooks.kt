package app.hito.kit.media

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.QueryParam
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.Playlists
import app.hito.kit.library.Likes
import app.hito.kit.library.Track
import app.hito.kit.playback.SourceAttachment
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class AudiobookAnchor(
    @SerialName("audiobook_id") val audiobookId: String,
    @SerialName("entry_id") val entryId: String,
    @SerialName("recording_id") val recordingId: String
)

class Audiobooks(private val api: HitoAPI) {
    data class Shelf(
        val books: List<Playlist>,
        val next: String?
    )

    data class Chapter(
        val entryId: String,
        val track: Track
    ) {
        val id: String
            get() = entryId
    }

    data class Bookmark(
        val id: String,
        val label: String,
        val positionMs: Int,
        val chapterIndex: Int
    )

    data class Continuation(
        val index: Int,
        val positionMs: Int
    )

    data class Overall(
        val fraction: Double,
        val left: String
    )

    data class Book(
        val playlist: Playlist,
        val chapters: List<Chapter>,
        val bookmarks: List<Bookmark>,
        val continuation: Continuation?
    ) {
        val anchors: List<AudiobookAnchor>
            get() = chapters.map {
                AudiobookAnchor(audiobookId = playlist.id, entryId = it.entryId, recordingId = it.track.id)
            }

        val continueLabel: String?
            get() = continuation?.let {
                "Continue ch. ${it.index + 1} · ${SourceAttachment.clock(it.positionMs)}"
            }

        val overall: Overall?
            get() {
                val cont = continuation ?: return null
                if (!chapters.all { it.track.durationMs > 0 }) return null
                val total = chapters.sumOf { it.track.durationMs }
                val before = chapters.take(cont.index).sumOf { it.track.durationMs }
                val done = before + minOf(cont.positionMs, chapters[cont.index].track.durationMs)
                return Overall(
                    fraction = done.toDouble() / total.toDouble(),
                    left = "${Podcasts.Episode.long(maxOf(0, total - done))} left"
                )
            }
    }

    @Serializable
    internal data class Pagination(
        @SerialName("next_cursor") val nextCursor: String? = null
    )

    @Serializable
    internal data class ShelfWire(
        val items: List<Playlist>,
        val pagination: Pagination
    )

    @Serializable
    internal data class BookmarkWire(
        val id: String,
        @SerialName("entry_id") val entryId: String,
        @SerialName("position_ms") val positionMs: Int,
        val label: String
    )

    @Serializable
    internal data class Progress(
        @SerialName("position_ms") val positionMs: Int
    )

    @Serializable
    internal data class ContinuationWire(
        val chapter: AudiobookAnchor,
        val progress: Progress? = null
    )

    @Serializable
    internal data class Detail(
        val playlist: Playlist,
        val chapters: List<Playlists.Entry>,
        val bookmarks: List<BookmarkWire>,
        val continuation: ContinuationWire? = null
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class Create(
        @SerialName("playlist_id") val playlistId: String,
        @EncodeDefault val kind: String = "audiobook_create"
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class BookmarkCreate(
        @SerialName("audiobook_id") val audiobookId: String,
        @SerialName("bookmark_id") val bookmarkId: String,
        @SerialName("entry_id") val entryId: String,
        @SerialName("recording_id") val recordingId: String,
        @SerialName("position_ms") val positionMs: Int,
        val label: String,
        @EncodeDefault val kind: String = "audiobook_bookmark_create"
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class BookmarkRemove(
        @SerialName("audiobook_id") val audiobookId: String,
        @SerialName("bookmark_id") val bookmarkId: String,
        @EncodeDefault val kind: String = "audiobook_bookmark_remove"
    )

    @Serializable
    internal data class Change<Action>(
        val id: String,
        val action: Action
    )

    @Serializable
    internal data class Batch<Action>(
        @SerialName("device_id") val deviceId: String,
        val operations: List<Change<Action>>
    )

    suspend fun books(cursor: String?): Shelf {
        val query = mutableListOf(QueryParam("limit", SHELF_SIZE.toString()))
        if (cursor != null) query.add(QueryParam("cursor", cursor))
        val wire = api.get<ShelfWire>(listOf("api", "v1", "audiobooks", "page"), query)
        return Shelf(books = wire.items, next = wire.pagination.nextCursor)
    }

    suspend fun detail(id: String): Book {
        val wire = api.get<Detail>(listOf("api", "v1", "audiobooks", id))
        val chapters = wire.chapters.map { Chapter(entryId = it.entryId, track = it.track) }
        val indexOf = { entry: String ->
            chapters.indexOfFirst { it.entryId == entry }.takeIf { it >= 0 }
        }
        val continuation = wire.continuation?.let { found ->
            indexOf(found.chapter.entryId)?.let { position ->
                found.progress?.let { Continuation(index = position, positionMs = it.positionMs) }
            }
        }
        val bookmarks = wire.bookmarks.mapNotNull { mark ->
            indexOf(mark.entryId)?.let { idx ->
                Bookmark(id = mark.id, label = mark.label, positionMs = mark.positionMs, chapterIndex = idx)
            }
        }
        return Book(playlist = wire.playlist, chapters = chapters, bookmarks = bookmarks, continuation = continuation)
    }

    suspend fun create(from: String, device: String) {
        send(Create(playlistId = from), device = device)
    }

    suspend fun bookmark(anchor: AudiobookAnchor, at: Int, label: String, device: String): String {
        val id = UUID.randomUUID().toString().lowercase()
        send(
            BookmarkCreate(
                audiobookId = anchor.audiobookId,
                bookmarkId = id,
                entryId = anchor.entryId,
                recordingId = anchor.recordingId,
                positionMs = at,
                label = label
            ),
            device = device
        )
        return id
    }

    suspend fun removeBookmark(bookmark: String, from: String, device: String) {
        send(BookmarkRemove(audiobookId = from, bookmarkId = bookmark), device = device)
    }

    private suspend inline fun <reified Action> send(action: Action, device: String) {
        val change = Change(id = UUID.randomUUID().toString().lowercase(), action = action)
        val receipt = api.post<Batch<Action>, Likes.Receipt>(
            listOf("api", "v1", "sync"),
            Batch(deviceId = device, operations = listOf(change))
        )
        if (receipt.acknowledged.none { it.lowercase() == change.id }) {
            throw Likes.Problem.NotAcknowledged
        }
    }

    companion object {
        internal const val SHELF_SIZE: Int = 24
    }
}
