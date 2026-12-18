package app.hito.android.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.core.LibraryRow
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.browse.FilterChipPill
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.browse.PlaylistItemMenuSheet
import app.hito.android.ui.browse.TrackItemMenuSheet
import app.hito.android.ui.browse.readied
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.PlaylistDetail
import app.hito.kit.catalog.PlaylistDraft
import app.hito.kit.catalog.Playlists
import app.hito.kit.catalog.apply
import app.hito.kit.library.ItemAction
import app.hito.kit.library.Track
import app.hito.kit.playback.Playback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class PlaylistFilter {
    ALL,
    READY,
    NOT_READY
}

private data class FindingProgress(
    val done: Int,
    val total: Int
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun PlaylistScreen(
    playlist: Playlist,
    editing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var detail by remember(playlist.id) { mutableStateOf<PlaylistDetail?>(null) }
    var failed by remember(playlist.id) { mutableStateOf(false) }
    var filter by remember(playlist.id) { mutableStateOf(PlaylistFilter.ALL) }
    var tracks by remember(playlist.id) { mutableStateOf<List<Track>>(emptyList()) }
    var finding by remember(playlist.id) { mutableStateOf<FindingProgress?>(null) }
    var findNote by remember(playlist.id) { mutableStateOf<String?>(null) }
    var searchJob by remember(playlist.id) { mutableStateOf<Job?>(null) }
    var draft by remember(playlist.id) { mutableStateOf<PlaylistDraft?>(null) }
    var draftName by remember(playlist.id) { mutableStateOf("") }
    var draftRevision by remember(playlist.id) { mutableIntStateOf(0) }
    var saving by remember(playlist.id) { mutableStateOf(false) }
    var editProblem by remember(playlist.id) { mutableStateOf<String?>(null) }
    var showPlaylistMenu by remember(playlist.id) { mutableStateOf(false) }
    var menuTrack by remember(playlist.id) { mutableStateOf<Track?>(null) }

    val ready = remember(tracks) { tracks.filter { it.isPlayable } }
    val notReady = remember(tracks) { tracks.filter { !it.isPlayable } }
    val findable = remember(tracks) { tracks.filter { it.canFind } }
    val shown = when (filter) {
        PlaylistFilter.ALL -> tracks
        PlaylistFilter.READY -> ready
        PlaylistFilter.NOT_READY -> notReady
    }

    suspend fun load() {
        val currentApi = api ?: return
        failed = false
        try {
            val loaded = Playlists(api = currentApi).detail(playlist.id)
            detail = loaded
            tracks = loaded.tracks
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
        }
    }

    fun startEditing() {
        val currentDetail = detail ?: return
        if (playlist.kind != Playlist.Kind.LOCAL) return
        val newDraft = PlaylistDraft(name = currentDetail.playlist.name, entries = currentDetail.entries)
        draft = newDraft
        draftName = newDraft.name
        draftRevision += 1
        editProblem = null
    }

    fun entryFor(track: Track): String? {
        val entries = detail?.entries ?: return null
        val index = tracks.indexOfFirst { it.id == track.id }
        return if (index in entries.indices) entries[index].id else null
    }

    fun extraFor(track: Track): List<ItemAction> =
        if (playlist.kind == Playlist.Kind.LOCAL && entryFor(track) != null) {
            listOf(ItemAction.REMOVE_FROM_PLAYLIST)
        } else {
            emptyList()
        }

    fun removeEntry(track: Track) {
        val sync = model.accountSync ?: return
        val entry = entryFor(track) ?: return
        scope.launch {
            try {
                Playlists(api = sync.api).apply(
                    listOf(PlaylistDraft.Change.Remove(entry)),
                    to = playlist.id,
                    device = sync.device
                )
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                editProblem = "The track wasn't removed. Try again."
                model.handle(error)
            }
        }
    }

    fun saveDraft(currentDraft: PlaylistDraft) {
        val sync = model.accountSync ?: return
        val changes = currentDraft.changes
        if (changes.isEmpty()) {
            draft = null
            return
        }
        scope.launch {
            saving = true
            try {
                Playlists(api = sync.api).apply(changes, to = playlist.id, device = sync.device)
                draft = null
                editProblem = null
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                editProblem = "The changes weren't saved. Try again."
            } finally {
                saving = false
            }
        }
    }

    fun shiftEntry(currentDraft: PlaylistDraft, entry: String, delta: Int) {
        if (!currentDraft.move(entry, by = delta)) {
            editProblem = "This playlist's order can't be changed here. Try again later."
        } else {
            draftRevision += 1
        }
    }

    fun findAll() {
        val currentApi = api ?: return
        val ids = findable.map { it.id }
        findNote = null
        finding = FindingProgress(done = 0, total = ids.size)
        searchJob?.cancel()
        searchJob = scope.launch {
            try {
                val found = Playback(api = currentApi).find(ids) { id, result ->
                    if (result == Playback.Finding.Found) {
                        val index = tracks.indexOfFirst { it.id == id }
                        if (index >= 0) {
                            tracks = tracks.toMutableList().also { it[index] = it[index].readied() }
                        }
                    }
                    finding = finding?.let { it.copy(done = it.done + 1) }
                }
                findNote = if (found == 0) {
                    "No sources found. These tracks stay No source."
                } else {
                    "Found sources for $found of ${ids.size}."
                }
            } catch (_: CancellationException) {
                findNote = "Stopped looking. Tracks found so far are ready."
            } catch (error: Exception) {
                findNote = "The search stopped. Try again."
                model.handle(error)
            } finally {
                finding = null
            }
        }
    }

    LaunchedEffect(playlist.id, api) {
        if (detail == null) {
            load()
            if (editing) {
                startEditing()
            }
        }
    }

    DisposableEffect(playlist.id) {
        onDispose {
            searchJob?.cancel()
        }
    }

    val currentDetail = detail
    val currentDraft = draft

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HitoColors.Header)
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaylistCoverView(
                        playlist = playlist,
                        cover = currentDetail?.cover ?: PlaylistDetail.Cover.PlaylistCover,
                        size = 96.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = currentDetail?.origin
                                ?: if (playlist.kind == Playlist.Kind.FOLLOWED) "Followed playlist" else "Your playlist",
                            style = HitoTypography.label,
                            color = HitoColors.Soft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentDetail?.playlist?.name ?: playlist.name,
                            style = HitoTypography.display,
                            color = HitoColors.Text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        if (currentDetail != null) {
                            Text(
                                text = "${ready.size} of ${tracks.size} ready",
                                style = HitoTypography.small.tnum(),
                                color = HitoColors.Text
                            )
                        }
                    }
                }

                if (tracks.isNotEmpty()) {
                    val fraction = (ready.size.toFloat() / tracks.size.toFloat()).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Text.copy(alpha = 0.2f))
                            .clearAndSetSemantics {}
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(HitoColors.Text)
                        )
                    }
                }

                if (tracks.isEmpty() && currentDetail != null && currentDraft == null) {
                    HitoIconButton(
                        icon = "more",
                        label = "More actions",
                        size = 48.dp,
                        color = HitoColors.Text,
                        onClick = { showPlaylistMenu = true }
                    )
                }

                if (tracks.isNotEmpty() && currentDraft == null) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (ready.isNotEmpty()) {
                            PlayAllButton(
                                label = "Play ${ready.size} ready",
                                stretch = false,
                                modifier = Modifier.weight(1f, fill = true),
                                onClick = {
                                    player?.play(ready, at = 0, from = playlist.name, playlist = playlist)
                                }
                            )
                        }
                        val currentFinding = finding
                        if (currentFinding != null) {
                            PlaylistOutlineAction(
                                title = "Finding ${minOf(currentFinding.done + 1, currentFinding.total)} of ${currentFinding.total}…",
                                busy = true,
                                modifier = Modifier
                                    .weight(1f, fill = true)
                                    .semantics {
                                        contentDescription = "Finding ${minOf(currentFinding.done + 1, currentFinding.total)} of ${currentFinding.total}. Tap to stop looking for sources"
                                    },
                                onClick = { searchJob?.cancel() }
                            )
                        } else if (findable.isNotEmpty()) {
                            PlaylistOutlineAction(
                                title = "Find ${findable.size}",
                                busy = false,
                                modifier = Modifier
                                    .weight(1f, fill = true)
                                    .semantics {
                                        contentDescription = "Find sources for ${findable.size} tracks that aren't ready"
                                    },
                                onClick = { findAll() }
                            )
                        }
                        HitoIconButton(
                            icon = "more",
                            label = "More actions",
                            size = 48.dp,
                            color = HitoColors.Text,
                            onClick = { showPlaylistMenu = true }
                        )
                    }
                    val note = findNote
                    if (note != null) {
                        Text(
                            text = note,
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }
            }
        }

        if (failed) {
            item {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "This playlist didn't load.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                    TextAction(title = "Try again") {
                        scope.launch { load() }
                    }
                }
            }
        } else if (currentDetail == null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .defaultMinSize(minHeight = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = HitoColors.Soft)
                }
            }
        }

        if (playlist.kind == Playlist.Kind.FOLLOWED && !failed) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 12.dp)
                ) {
                    PlaylistFollowCard(
                        playlistId = playlist.id,
                        onChanged = { load() }
                    )
                }
            }
        }

        if (!failed && currentDetail != null) {
            if (currentDraft != null) {
                item(key = "editor-$draftRevision") {
                    val byEntry = remember(currentDetail, tracks) {
                        currentDetail.entries.map { it.id }.zip(tracks).toMap()
                    }
                    val currentEntries = currentDraft.entries
                    val unavailable = currentEntries.filter { byEntry[it]?.isPlayable == false }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Edit playlist",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(HitoColors.Field)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            BasicTextField(
                                value = draftName,
                                onValueChange = {
                                    draftName = it
                                    currentDraft.name = it
                                },
                                singleLine = true,
                                textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                                cursorBrush = SolidColor(HitoColors.Focus),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = "Playlist name" }
                            )
                            if (draftName.isEmpty()) {
                                Text(
                                    text = "Playlist name",
                                    style = HitoTypography.body,
                                    color = HitoColors.Quiet
                                )
                            }
                        }
                        if (unavailable.isNotEmpty()) {
                            TextAction(title = "Remove ${unavailable.size} without a source") {
                                unavailable.forEach { currentDraft.remove(it) }
                                draftRevision += 1
                            }
                        }
                        currentEntries.forEach { entry ->
                            val track = byEntry[entry]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (track != null) {
                                    LibraryRow(
                                        track = track,
                                        showsTime = false,
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    Box(modifier = Modifier.weight(1f))
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 44.dp)
                                        .alpha(if (currentEntries.firstOrNull() == entry) 0.35f else 1f)
                                        .clickable(
                                            enabled = currentEntries.firstOrNull() != entry,
                                            role = Role.Button
                                        ) {
                                            shiftEntry(currentDraft, entry, -1)
                                        }
                                        .semantics { contentDescription = "Move up" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(
                                        name = "chevron-down",
                                        size = 16.dp,
                                        tint = HitoColors.Soft,
                                        modifier = Modifier.rotate(180f)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 44.dp)
                                        .alpha(if (currentEntries.lastOrNull() == entry) 0.35f else 1f)
                                        .clickable(
                                            enabled = currentEntries.lastOrNull() != entry,
                                            role = Role.Button
                                        ) {
                                            shiftEntry(currentDraft, entry, 1)
                                        }
                                        .semantics { contentDescription = "Move down" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(
                                        name = "chevron-down",
                                        size = 16.dp,
                                        tint = HitoColors.Soft
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 44.dp)
                                        .clickable(role = Role.Button) {
                                            currentDraft.remove(entry)
                                            draftRevision += 1
                                        }
                                        .semantics {
                                            contentDescription = "Remove ${track?.title ?: "track"} from playlist"
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(
                                        name = "close",
                                        size = 16.dp,
                                        tint = HitoColors.Soft
                                    )
                                }
                            }
                        }
                        val currentEditProblem = editProblem
                        if (currentEditProblem != null) {
                            Text(
                                text = currentEditProblem,
                                style = HitoTypography.small,
                                color = HitoColors.Warning,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, HitoColors.Line, CircleShape)
                                    .clickable(enabled = !saving, role = Role.Button) {
                                        draft = null
                                        editProblem = null
                                    }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Discard changes",
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text
                                )
                            }
                            PrimaryButton(
                                title = "Save changes",
                                busyTitle = "Saving…",
                                busy = saving,
                                enabled = !saving && draftName.trim().isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = { saveDraft(currentDraft) }
                            )
                        }
                    }
                }
            } else if (tracks.isEmpty()) {
                item {
                    Text(
                        text = "No tracks in this playlist yet.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            } else {
                val currentEditProblem = editProblem
                if (currentEditProblem != null) {
                    item {
                        Text(
                            text = currentEditProblem,
                            style = HitoTypography.small,
                            color = HitoColors.Warning,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                }
                item {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 12.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChipPill(
                            title = "All ${tracks.size}",
                            selected = filter == PlaylistFilter.ALL,
                            onClick = { filter = PlaylistFilter.ALL }
                        )
                        FilterChipPill(
                            title = "Ready ${ready.size}",
                            selected = filter == PlaylistFilter.READY,
                            onClick = { filter = PlaylistFilter.READY }
                        )
                        FilterChipPill(
                            title = "Not ready ${tracks.size - ready.size}",
                            selected = filter == PlaylistFilter.NOT_READY,
                            onClick = { filter = PlaylistFilter.NOT_READY }
                        )
                    }
                }
                items(shown, key = { it.id }) { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp)
                            .combinedClickable(
                                onClick = {
                                    val index = shown.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    player?.play(shown, at = index, from = playlist.name, playlist = playlist)
                                },
                                onLongClick = { menuTrack = track }
                            ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LibraryRow(
                            track = track,
                            isCurrent = currentTrack?.id == track.id,
                            showsTime = false,
                            gap = 12.dp,
                            dimsUnavailable = true,
                            modifier = Modifier.weight(1f)
                        )
                        HitoIconButton(
                            icon = "more-vertical",
                            label = "More actions for ${track.title}",
                            color = HitoColors.Quiet,
                            onClick = { menuTrack = track }
                        )
                    }
                }
            }
        }
    }

    if (showPlaylistMenu) {
        PlaylistItemMenuSheet(
            playlist = playlist,
            onDismiss = { showPlaylistMenu = false },
            ready = ready.size,
            editsHere = true,
            onChanged = { navigator.pop() },
            onEdit = { startEditing() }
        )
    }

    val activeMenuTrack = menuTrack
    TrackItemMenuSheet(
        track = activeMenuTrack,
        onDismiss = { menuTrack = null },
        extra = activeMenuTrack?.let { extraFor(it) } ?: emptyList(),
        onAction = { action ->
            if (action == ItemAction.REMOVE_FROM_PLAYLIST && activeMenuTrack != null) {
                removeEntry(activeMenuTrack)
            }
        }
    )
}

@Composable
private fun PlaylistOutlineAction(
    title: String,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .border(1.dp, HitoColors.Text.copy(alpha = 0.4f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = HitoColors.Soft,
                strokeWidth = 2.dp
            )
        } else {
            Canvas(modifier = Modifier.size(10.dp)) {
                drawCircle(
                    color = HitoColors.Warning,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
        Text(
            text = title,
            style = HitoTypography.bodyMedium.tnum(),
            color = HitoColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PlaylistCoverView(
    playlist: Playlist,
    cover: PlaylistDetail.Cover,
    size: Dp,
    modifier: Modifier = Modifier
) {
    when (cover) {
        PlaylistDetail.Cover.PlaylistCover -> {
            Cover(
                path = playlist.artworkPath,
                size = size,
                radius = 10.dp,
                mark = "playlist",
                modifier = modifier
            )
        }
        is PlaylistDetail.Cover.TrackCover -> {
            Cover(
                path = listOf("api", "v1", "recordings", cover.trackId, "artwork"),
                size = size,
                radius = 10.dp,
                mark = "playlist",
                modifier = modifier
            )
        }
        is PlaylistDetail.Cover.Mosaic -> {
            val ids = cover.trackIds
            val tileSize = size / 2
            Column(
                modifier = modifier
                    .size(size)
                    .clip(RoundedCornerShape(10.dp))
                    .clearAndSetSemantics {}
            ) {
                Row {
                    Cover(
                        path = listOf("api", "v1", "recordings", ids[0], "artwork"),
                        size = tileSize,
                        radius = 0.dp
                    )
                    Cover(
                        path = listOf("api", "v1", "recordings", ids[1], "artwork"),
                        size = tileSize,
                        radius = 0.dp
                    )
                }
                Row {
                    Cover(
                        path = listOf("api", "v1", "recordings", ids[2], "artwork"),
                        size = tileSize,
                        radius = 0.dp
                    )
                    Cover(
                        path = listOf("api", "v1", "recordings", ids[3], "artwork"),
                        size = tileSize,
                        radius = 0.dp
                    )
                }
            }
        }
    }
}
