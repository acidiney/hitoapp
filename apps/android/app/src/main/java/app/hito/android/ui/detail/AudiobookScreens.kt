package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.AudiobookRoute
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.Playlists
import app.hito.kit.media.Audiobooks
import app.hito.kit.playback.SourceAttachment
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AudiobooksSection(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var books by remember { mutableStateOf<List<Playlist>?>(null) }
    var next by remember { mutableStateOf<String?>(null) }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var adding by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var pickerExpanded by remember { mutableStateOf(false) }

    val candidates = remember(books, playlists) {
        val taken = (books ?: emptyList()).map { it.id }.toSet()
        playlists.filter { it.kind == Playlist.Kind.LOCAL && it.id !in taken }
    }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            val shelf = Audiobooks(api = currentApi).books(cursor = null)
            books = shelf.books
            next = shelf.next
            playlists = try {
                Playlists(api = currentApi).list()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            books = books ?: emptyList()
            problem = "Audiobooks didn't load. Pull to try again."
        }
    }

    fun loadMore() {
        val currentApi = api ?: return
        val cursor = next ?: return
        scope.launch {
            try {
                val shelf = Audiobooks(api = currentApi).books(cursor = cursor)
                books = (books ?: emptyList()) + shelf.books
                next = shelf.next
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
    }

    fun add(playlist: Playlist) {
        val sync = model.accountSync ?: return
        scope.launch {
            adding = playlist.id
            try {
                Audiobooks(api = sync.api).create(from = playlist.id, device = sync.device)
                problem = null
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "Your audiobook request was not confirmed."
            } finally {
                adding = null
            }
        }
    }

    LaunchedEffect(api) {
        load()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HitoColors.Field)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Add an audiobook",
                style = HitoTypography.section,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Group an editable playlist into ordered chapters and it will appear here.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            Box {
                val enabled = adding == null && candidates.isNotEmpty()
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .alpha(if (candidates.isEmpty()) 0.5f else 1f)
                        .clip(CircleShape)
                        .background(HitoColors.Accent)
                        .clickable(enabled = enabled, role = Role.Button) {
                            pickerExpanded = true
                        }
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (adding != null) "Adding audiobook…" else "Add audiobook from a playlist",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.OnAccent
                    )
                }
                DropdownMenu(
                    expanded = pickerExpanded,
                    onDismissRequest = { pickerExpanded = false },
                    containerColor = HitoColors.Menu
                ) {
                    candidates.forEach { playlist ->
                        DropdownMenuItem(
                            text = { Text(playlist.name, color = HitoColors.Text) },
                            onClick = {
                                pickerExpanded = false
                                add(playlist)
                            }
                        )
                    }
                }
            }
            val currentProblem = problem
            if (currentProblem != null) {
                Text(
                    text = currentProblem,
                    style = HitoTypography.small,
                    color = HitoColors.Warning,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }

        val currentBooks = books
        if (currentBooks != null) {
            if (currentBooks.isEmpty()) {
                Text(
                    text = "No audiobooks yet",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.Text
                )
            } else {
                Text(
                    text = "Audiobooks",
                    style = HitoTypography.section,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                currentBooks.forEach { book ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clickable(role = Role.Button) {
                                navigator.navigate(HitoRoute.AudiobookDetail(AudiobookRoute(book)))
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Cover(
                            path = book.artworkPath,
                            size = 44.dp,
                            mark = "book"
                        )
                        Text(
                            text = book.name,
                            style = HitoTypography.body,
                            color = HitoColors.Text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        HitoIcon(
                            name = "chevron-right",
                            size = 16.dp,
                            tint = HitoColors.Quiet
                        )
                    }
                }
                if (next != null) {
                    TextAction(title = "Show more audiobooks") {
                        loadMore()
                    }
                }
            }
        } else {
            Text(
                text = "Loading audiobooks…",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudiobookScreen(
    route: AudiobookRoute,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    var book by remember(route.playlist.id) { mutableStateOf<Audiobooks.Book?>(null) }
    var failed by remember(route.playlist.id) { mutableStateOf(false) }
    var label by remember(route.playlist.id) { mutableStateOf("") }
    var saving by remember(route.playlist.id) { mutableStateOf(false) }
    var problem by remember(route.playlist.id) { mutableStateOf<String?>(null) }
    var refreshing by remember(route.playlist.id) { mutableStateOf(false) }

    fun play(currentBook: Audiobooks.Book, index: Int, positionMs: Int) {
        player?.playAudiobook(
            tracks = currentBook.chapters.map { it.track },
            anchors = currentBook.anchors,
            at = index,
            from = currentBook.playlist.name,
            startingAt = positionMs.toDouble() / 1000.0
        )
    }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            book = Audiobooks(api = currentApi).detail(route.playlist.id)
            failed = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = book == null
        }
    }

    fun addBookmark(currentBook: Audiobooks.Book, index: Int, positionSec: Double) {
        val sync = model.accountSync ?: return
        val trimmed = label.trim()
        if (trimmed.isEmpty() || saving) return
        scope.launch {
            saving = true
            try {
                Audiobooks(api = sync.api).bookmark(
                    anchor = currentBook.anchors[index],
                    at = (positionSec * 1000.0).toInt(),
                    label = trimmed,
                    device = sync.device
                )
                label = ""
                problem = null
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "A bookmark change is in progress or needs a retry."
            } finally {
                saving = false
            }
        }
    }

    fun removeBookmark(mark: Audiobooks.Bookmark, fromBook: Audiobooks.Book) {
        val sync = model.accountSync ?: return
        scope.launch {
            saving = true
            try {
                Audiobooks(api = sync.api).removeBookmark(
                    bookmark = mark.id,
                    from = fromBook.playlist.id,
                    device = sync.device
                )
                problem = null
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "A bookmark change is in progress or needs a retry."
            } finally {
                saving = false
            }
        }
    }

    LaunchedEffect(route.playlist.id, api) {
        load()
    }

    val loadedBook = book

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                try {
                    load()
                } finally {
                    refreshing = false
                }
            }
        },
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Cover(
                            path = route.playlist.artworkPath,
                            size = 96.dp,
                            radius = 10.dp,
                            mark = "book"
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Audiobook",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.Soft
                            )
                            Text(
                                text = loadedBook?.playlist?.name ?: route.playlist.name,
                                style = HitoTypography.title,
                                color = HitoColors.Text,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                            if (loadedBook != null) {
                                val count = loadedBook.chapters.size
                                Text(
                                    text = "$count ${if (count == 1) "chapter" else "chapters"}",
                                    style = HitoTypography.body.tnum(),
                                    color = HitoColors.Soft
                                )
                            }
                        }
                    }

                    val overall = loadedBook?.overall
                    if (overall != null) {
                        val pct = (overall.fraction * 100.0).roundToInt().coerceIn(0, 100)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(HitoColors.Rest)
                                    .semantics {
                                        contentDescription = "Position in the audiobook, $pct percent"
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(overall.fraction.toFloat().coerceIn(0f, 1f))
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(HitoColors.Text)
                                )
                            }
                            Text(
                                text = "$pct% · ${overall.left}",
                                style = HitoTypography.small.tnum(),
                                color = HitoColors.Soft
                            )
                        }
                    }

                    if (loadedBook != null && loadedBook.chapters.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val continueLabel = loadedBook.continueLabel
                            val continuation = loadedBook.continuation
                            if (continueLabel != null && continuation != null) {
                                PlayAllButton(label = continueLabel) {
                                    play(loadedBook, index = continuation.index, positionMs = continuation.positionMs)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, HitoColors.Line, CircleShape)
                                    .clickable(role = Role.Button) {
                                        play(loadedBook, index = 0, positionMs = 0)
                                    }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Play from the beginning",
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            val currentProblem = problem
            if (currentProblem != null) {
                item {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = HitoColors.Warning,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            if (loadedBook != null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Chapters",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = "This audiobook follows the chapters in its playlist.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        if (loadedBook.chapters.isEmpty()) {
                            Text(
                                text = "No chapters yet",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                        }
                    }
                }

                itemsIndexed(loadedBook.chapters, key = { _, ch -> ch.id }) { index, chapter ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clickable(role = Role.Button) {
                                play(loadedBook, index = index, positionMs = 0)
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = HitoTypography.smallStrong.tnum(),
                            color = HitoColors.Quiet,
                            modifier = Modifier.width(28.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = chapter.track.title.ifEmpty { "Untitled chapter" },
                                style = HitoTypography.body,
                                color = if (currentTrack?.id == chapter.track.id) HitoColors.Focus else HitoColors.Text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (chapter.track.isPlayable) {
                                    SourceAttachment.clock(chapter.track.durationMs)
                                } else {
                                    "Chapter unavailable"
                                },
                                style = HitoTypography.small.tnum(),
                                color = if (chapter.track.isPlayable) HitoColors.Quiet else HitoColors.Warning
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Bookmarks",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                        if (loadedBook.bookmarks.isEmpty()) {
                            Text(
                                text = "No bookmarks yet.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                        }
                    }
                }

                items(loadedBook.bookmarks, key = { "bm-${it.id}" }) { mark ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(role = Role.Button) {
                                    play(loadedBook, index = mark.chapterIndex, positionMs = mark.positionMs)
                                }
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = mark.label,
                                style = HitoTypography.body,
                                color = HitoColors.Text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Ch. ${mark.chapterIndex + 1} · ${SourceAttachment.clock(mark.positionMs)}",
                                style = HitoTypography.small.tnum(),
                                color = HitoColors.Quiet
                            )
                        }
                        HitoIconButton(
                            icon = "close",
                            label = "Remove bookmark ${mark.label}",
                            color = HitoColors.Quiet,
                            onClick = { if (!saving) removeBookmark(mark, loadedBook) }
                        )
                    }
                }

                item {
                    val activeChapterIndex = currentTrack?.id?.let { trackId ->
                        loadedBook.chapters.indexOfFirst { it.track.id == trackId }.takeIf { it >= 0 }
                    }
                    AddBookmarkSection(
                        activeChapterIndex = activeChapterIndex,
                        label = label,
                        onLabelChange = { label = it },
                        saving = saving,
                        onSave = { positionSec ->
                            if (activeChapterIndex != null) {
                                addBookmark(loadedBook, index = activeChapterIndex, positionSec = positionSec)
                            }
                        }
                    )
                }
            } else if (failed) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "This audiobook didn't load.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        TextAction(title = "Check audiobook") {
                            scope.launch { load() }
                        }
                    }
                }
            } else {
                item {
                    Text(
                        text = "Checking audiobook…",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
            }
        }
    }
}

@Composable
private fun AddBookmarkSection(
    activeChapterIndex: Int?,
    label: String,
    onLabelChange: (String) -> Unit,
    saving: Boolean,
    onSave: (Double) -> Unit
) {
    val player = LocalHitoPlayer.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Add a bookmark",
            style = HitoTypography.bodyStrong,
            color = HitoColors.Text
        )
        if (activeChapterIndex != null && player != null) {
            val positionSec by player.positionSec.collectAsState()
            Text(
                text = "Ch. ${activeChapterIndex + 1} · ${SourceAttachment.clock((positionSec * 1000.0).toInt())}",
                style = HitoTypography.small.tnum(),
                color = HitoColors.Quiet
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Raised)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = label,
                        onValueChange = onLabelChange,
                        singleLine = true,
                        textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                        cursorBrush = SolidColor(HitoColors.Focus),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Label" }
                    )
                    if (label.isEmpty()) {
                        Text(
                            text = "Label",
                            style = HitoTypography.body,
                            color = HitoColors.Quiet
                        )
                    }
                }
                val canSave = !saving && label.trim().isNotEmpty()
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .alpha(if (canSave) 1f else 0.4f)
                        .clip(CircleShape)
                        .clickable(enabled = canSave, role = Role.Button) {
                            onSave(positionSec)
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (saving) "Saving bookmark change…" else "Save",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Focus
                    )
                }
            }
        } else {
            Text(
                text = "Bookmarks need a chapter that is available to play. Play a chapter of this audiobook first.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }
    }
}
