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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.AlbumTrackRow
import app.hito.android.core.Cover
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.formatDurationLong
import app.hito.android.ui.browse.AlbumItemMenuSheet
import app.hito.android.ui.browse.FilterChipPill
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.browse.TrackItemMenuSheet
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.AlbumEditions
import app.hito.kit.catalog.CatalogAnchor
import app.hito.kit.catalog.CompleteAlbum
import app.hito.kit.catalog.EditionOption
import app.hito.kit.catalog.EditionRead
import app.hito.kit.catalog.EditionTrack
import app.hito.kit.catalog.TrackAudio
import app.hito.kit.library.Album
import app.hito.kit.library.AlbumDetail
import app.hito.kit.library.ItemAction
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class PendingEditionChoice(
    val option: EditionOption,
    val request: UUID
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AlbumScreen(
    album: Album,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val retries by model.artworkRetries.collectAsState()
    val scope = rememberCoroutineScope()

    var detail by remember(album.id) { mutableStateOf<AlbumDetail?>(null) }
    var failed by remember(album.id) { mutableStateOf(false) }
    var edition by remember(album.id) { mutableStateOf<EditionRead?>(null) }
    var onlyMine by remember(album.id) { mutableStateOf(false) }
    var adding by remember(album.id) { mutableStateOf<Set<String>>(emptySet()) }
    var notes by remember(album.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var adder by remember(album.id) { mutableStateOf<Job?>(null) }
    var addProblem by remember(album.id) { mutableStateOf<String?>(null) }
    var editionFailed by remember(album.id) { mutableStateOf(false) }
    var options by remember(album.id) { mutableStateOf<List<EditionOption>?>(null) }
    var optionsNote by remember(album.id) { mutableStateOf<String?>(null) }
    var choosing by remember(album.id) { mutableStateOf<EditionOption?>(null) }
    var unsaved by remember(album.id) { mutableStateOf<PendingEditionChoice?>(null) }
    var editionNote by remember(album.id) { mutableStateOf<String?>(null) }
    var choosingArtist by remember(album.id) { mutableStateOf(false) }
    var refreshing by remember(album.id) { mutableStateOf(false) }
    var editionMenuExpanded by remember(album.id) { mutableStateOf(false) }
    var showAlbumMenu by remember(album.id) { mutableStateOf(false) }
    var menuTrack by remember(album.id) { mutableStateOf<Track?>(null) }

    val tracks: List<Track> = detail?.tracks ?: emptyList()
    val anchor: CatalogAnchor? = detail?.anchor ?: detail?.savedEdition?.let {
        CatalogAnchor(recordingId = it.recordingId, associationId = it.associationId)
    }
    val complete: CompleteAlbum? = (edition as? EditionRead.Available)?.album
    val playable: List<Track> = remember(complete, tracks) {
        if (complete == null) {
            tracks
        } else {
            val owned = complete.tracks.mapNotNull { it.owned }
            val ids = owned.map { it.id }.toSet()
            owned + tracks.filter { it.id !in ids }
        }
    }

    val shownAlbum = detail?.album ?: album
    val facts: String = remember(shownAlbum) {
        val count = "${shownAlbum.trackCount} ${if (shownAlbum.trackCount == 1) "track" else "tracks"}"
        val length = shownAlbum.durationMs?.takeIf { it >= 60_000 }?.let { formatDurationLong(it) }
        listOfNotNull(shownAlbum.credit, count, length).joinToString(" · ")
    }

    val chosenName: String? = remember(complete, options) {
        complete?.let { currentComplete ->
            options?.firstOrNull { it.id == currentComplete.editionId }?.name ?: currentComplete.editionName
        }
    }

    suspend fun load() {
        val currentApi = api ?: return
        failed = false
        val loadedDetail = try {
            Library(api = currentApi).album(album.id)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
            return
        }
        detail = loadedDetail
        editionFailed = false
        if (loadedDetail.savedEdition != null) {
            try {
                edition = AlbumEditions(api = currentApi).read(album.id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                editionFailed = true
                model.handle(error)
            }
        } else {
            edition = null
        }
        if (loadedDetail.needsChoice) {
            editionNote = "The saved edition can't be used any more. Choose the edition again."
        }
        val activeAnchor = loadedDetail.anchor ?: loadedDetail.savedEdition?.let {
            CatalogAnchor(recordingId = it.recordingId, associationId = it.associationId)
        }
        if (options != null || activeAnchor == null) return
        try {
            options = AlbumEditions(api = currentApi).options(forTitle = loadedDetail.album.title, anchor = activeAnchor)
        } catch (error: CancellationException) {
            throw error
        } catch (unavailable: EditionOption.Unavailable) {
            options = emptyList()
            optionsNote = unavailable.reason
        } catch (_: Exception) {
            options = emptyList()
            optionsNote = "Editions didn't load. Open the album again to retry."
        }
    }

    suspend fun addTrack(track: EditionTrack, inAlbum: CompleteAlbum): Boolean {
        val currentApi = api ?: return false
        val saved = detail?.savedEdition ?: return false
        adding = adding + track.id
        addProblem = null
        try {
            when (val result = AlbumEditions(api = currentApi).add(track, of = inAlbum, release = album.id, saved = saved)) {
                is TrackAudio.Saved -> {
                    val current = (edition as? EditionRead.Available)?.album
                    if (current != null) {
                        edition = EditionRead.Available(current.replacing(track.id, with = result.track))
                    }
                }
                is TrackAudio.Missing -> {
                    notes = notes + (track.id to result.reason)
                }
            }
            return true
        } catch (error: CancellationException) {
            throw error
        } catch (_: HitoAPI.Problem.NoAnswer) {
            addProblem = "Hito can't reach your server. Tracks not added yet are unchanged."
            model.handle(HitoAPI.Problem.NoAnswer)
            return false
        } catch (error: Exception) {
            notes = notes + (track.id to PluginTrouble.message(error, "Couldn't find audio"))
            model.handle(error)
            return true
        } finally {
            adding = adding - track.id
        }
    }

    fun addAll(missing: List<EditionTrack>) {
        adder?.cancel()
        adder = scope.launch {
            for (track in missing) {
                if (!isActive) return@launch
                val current = (edition as? EditionRead.Available)?.album ?: return@launch
                if (!addTrack(track, current)) return@launch
            }
        }
    }

    fun choose(option: EditionOption, request: UUID) {
        val currentApi = api ?: return
        val activeAnchor = anchor ?: return
        val revision = detail?.choiceRevision ?: return
        scope.launch {
            val editions = AlbumEditions(api = currentApi)
            choosing = option
            editionNote = null
            unsaved = null
            try {
                val read = editions.preview(option, release = album.id, anchor = activeAnchor)
                if (read !is EditionRead.Available) {
                    if (read is EditionRead.Unavailable) {
                        editionNote = read.reason
                    }
                    return@launch
                }
                editions.choose(option, release = album.id, anchor = activeAnchor, revision = revision, request = request)
                edition = read
                notes = emptyMap()
                detail = Library(api = currentApi).album(album.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: EditionOption.Changed) {
                editionNote = "This album's edition changed somewhere else. Choose again."
                load()
            } catch (_: HitoAPI.Problem.NoAnswer) {
                editionNote = "Hito didn't answer, so the edition may not be saved."
                unsaved = PendingEditionChoice(option = option, request = request)
            } catch (error: Exception) {
                editionNote = "The edition wasn't saved."
                model.handle(error)
            } finally {
                choosing = null
            }
        }
    }

    fun forget() {
        val currentApi = api ?: return
        val revision = detail?.choiceRevision ?: return
        scope.launch {
            try {
                AlbumEditions(api = currentApi).forget(release = album.id, revision = revision, request = UUID.randomUUID())
                edition = null
                notes = emptyMap()
                onlyMine = false
                detail = Library(api = currentApi).album(album.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: EditionOption.Changed) {
                editionNote = "This album's edition changed somewhere else."
                load()
            } catch (error: Exception) {
                editionNote = "The edition wasn't forgotten."
                model.handle(error)
            }
        }
    }

    LaunchedEffect(album.id, api) {
        if (detail == null) {
            load()
        }
    }

    DisposableEffect(album.id) {
        onDispose {
            adder?.cancel()
        }
    }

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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Cover(
                        path = album.artworkPath,
                        size = 96.dp,
                        radius = 10.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = listOfNotNull("Album", album.year?.toString()).joinToString(" · "),
                            style = HitoTypography.small.tnum(),
                            color = HitoColors.Soft
                        )
                        Text(
                            text = album.title,
                            style = HitoTypography.pageTitle,
                            color = HitoColors.Text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = facts,
                            style = HitoTypography.small.tnum(),
                            color = HitoColors.Quiet
                        )
                    }
                }
            }

            if (complete != null) {
                item {
                    AlbumProgressLine(
                        owned = complete.ownedCount,
                        total = complete.tracks.size
                    )
                }
            }

            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playable.isNotEmpty()) {
                        PlayAllButton(label = "Play") {
                            player?.play(playable, at = 0, from = album.title)
                        }
                    }
                    if (complete != null) {
                        val missing = complete.addable.filter { notes[it.id] == null }
                        if (missing.isNotEmpty()) {
                            AddOthersButton(
                                count = missing.size,
                                busy = adding.isNotEmpty(),
                                onClick = { addAll(missing) }
                            )
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        HitoIconButton(
                            icon = "more",
                            label = "More actions",
                            size = 48.dp,
                            color = HitoColors.Text,
                            onClick = { showAlbumMenu = true }
                        )
                    }
                }
            }

            if (failed) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "This album didn't load.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        TextAction(title = "Try again") {
                            scope.launch { load() }
                        }
                    }
                }
            } else if (detail == null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = HitoColors.Soft)
                    }
                }
            }

            if (editionFailed) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "The album's full track list didn't load.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        TextAction(title = "Try again") {
                            scope.launch { load() }
                        }
                    }
                }
            }

            val currentAddProblem = addProblem
            if (currentAddProblem != null) {
                item {
                    Text(
                        text = currentAddProblem,
                        style = HitoTypography.small,
                        color = HitoColors.Warning,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            if (complete != null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChipPill(
                            title = "All ${complete.tracks.size}",
                            selected = !onlyMine,
                            onClick = { onlyMine = false }
                        )
                        FilterChipPill(
                            title = "In my library ${complete.ownedCount}",
                            selected = onlyMine,
                            onClick = { onlyMine = true }
                        )
                    }
                }
            }

            if (anchor != null || detail?.needsChoice == true) {
                item {
                    Box {
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .border(1.dp, HitoColors.Line, CircleShape)
                                .clickable(enabled = choosing == null, role = Role.Button) {
                                    editionMenuExpanded = true
                                }
                                .padding(horizontal = 16.dp)
                                .semantics {
                                    contentDescription = "Edition, ${chosenName ?: "not chosen"}"
                                },
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Edition",
                                style = HitoTypography.small,
                                color = HitoColors.Quiet
                            )
                            Text(
                                text = choosing?.name ?: chosenName ?: "Choose",
                                style = HitoTypography.bodyMedium,
                                color = HitoColors.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (choosing != null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = HitoColors.Soft,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                HitoIcon(
                                    name = "chevron-down",
                                    size = 14.dp,
                                    tint = HitoColors.Text
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = editionMenuExpanded,
                            onDismissRequest = { editionMenuExpanded = false },
                            containerColor = HitoColors.Menu
                        ) {
                            val currentOptions = options
                            if (currentOptions == null) {
                                DropdownMenuItem(
                                    text = { Text("Looking for editions…", color = HitoColors.Soft) },
                                    enabled = false,
                                    onClick = {}
                                )
                            } else {
                                if (currentOptions.isEmpty()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                optionsNote ?: "No editions found for this album",
                                                color = HitoColors.Soft
                                            )
                                        },
                                        enabled = false,
                                        onClick = {}
                                    )
                                }
                                currentOptions.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label, color = HitoColors.Text) },
                                        trailingIcon = if (option.id == complete?.editionId) {
                                            {
                                                HitoIcon(
                                                    name = "check",
                                                    size = 16.dp,
                                                    tint = HitoColors.Focus
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            editionMenuExpanded = false
                                            choose(option, request = UUID.randomUUID())
                                        }
                                    )
                                }
                            }
                            if (detail?.savedEdition != null) {
                                HorizontalDivider(color = HitoColors.BarLine)
                                DropdownMenuItem(
                                    text = { Text("Forget edition", color = HitoColors.Danger) },
                                    onClick = {
                                        editionMenuExpanded = false
                                        forget()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val currentEditionNote = editionNote
            if (currentEditionNote != null) {
                item {
                    Text(
                        text = currentEditionNote,
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
            }

            val pendingUnsaved = unsaved
            if (pendingUnsaved != null) {
                item {
                    TextAction(title = "Try saving again") {
                        choose(pendingUnsaved.option, request = pendingUnsaved.request)
                    }
                }
            }

            if (complete != null) {
                val editionRows = complete.tracks.filter { it.owned != null || !onlyMine }
                items(editionRows, key = { "ed-${it.id}" }) { editionTrack ->
                    val owned = editionTrack.owned
                    if (owned != null) {
                        AlbumOwnedTrackRow(
                            track = owned,
                            isCurrent = currentTrack?.id == owned.id,
                            onPlay = {
                                val index = playable.indexOfFirst { it.id == owned.id }.coerceAtLeast(0)
                                player?.play(playable, at = index, from = album.title)
                            },
                            onMore = { menuTrack = owned }
                        )
                    } else {
                        val finding = editionTrack.id in adding
                        val canAdd = complete.addable.any { it.id == editionTrack.id } && notes[editionTrack.id] == null
                        AlbumMissingTrackRow(
                            title = editionTrack.title,
                            note = notes[editionTrack.id] ?: editionTrack.note ?: "",
                            finding = finding,
                            canAdd = canAdd,
                            addEnabled = adding.isEmpty(),
                            onAdd = {
                                scope.launch { addTrack(editionTrack, complete) }
                            }
                        )
                    }
                }
                val editionOwnedIds = complete.tracks.mapNotNull { it.owned?.id }.toSet()
                val extraTracks = tracks.filter { it.id !in editionOwnedIds }
                items(extraTracks, key = { "extra-${it.id}" }) { track ->
                    AlbumOwnedTrackRow(
                        track = track,
                        isCurrent = currentTrack?.id == track.id,
                        onPlay = {
                            val index = playable.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            player?.play(playable, at = index, from = album.title)
                        },
                        onMore = { menuTrack = track }
                    )
                }
            } else {
                val currentEdition = edition
                if (currentEdition is EditionRead.Unavailable) {
                    item {
                        Text(
                            text = currentEdition.reason,
                            style = HitoTypography.small,
                            color = HitoColors.Quiet
                        )
                    }
                }
                items(tracks, key = { it.id }) { track ->
                    AlbumOwnedTrackRow(
                        track = track,
                        isCurrent = currentTrack?.id == track.id,
                        onPlay = {
                            val index = playable.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            player?.play(playable, at = index, from = album.title)
                        },
                        onMore = { menuTrack = track }
                    )
                }
            }
        }
    }

    if (showAlbumMenu) {
        AlbumItemMenuSheet(
            album = album,
            onDismiss = { showAlbumMenu = false },
            onAction = { action ->
                when (action) {
                    ItemAction.PLAY -> player?.play(playable, at = 0, from = album.title)
                    ItemAction.PLAY_NEXT -> tracks.forEach { player?.playNext(it) }
                    ItemAction.CHOOSE_ARTIST -> choosingArtist = true
                    ItemAction.RETRY_ARTWORK -> retries.retry(album.artworkPath)
                    else -> Unit
                }
            }
        )
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )

    val firstTrack = tracks.firstOrNull()
    if (choosingArtist && firstTrack != null) {
        ArtistSheet(
            recordingId = firstTrack.id,
            credit = (detail?.album ?: album).credit,
            onDismiss = { choosingArtist = false },
            onChosen = {
                scope.launch {
                    options = null
                    optionsNote = null
                    load()
                    editionNote = "Artist saved. Choose the album's edition."
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlbumOwnedTrackRow(
    track: Track,
    isCurrent: Boolean,
    onPlay: () -> Unit,
    onMore: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onMore
            ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumTrackRow(
            track = track,
            isCurrent = isCurrent,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .semantics { contentDescription = "In your library" },
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(
                name = "check",
                size = 16.dp,
                tint = HitoColors.Focus
            )
        }
        HitoIconButton(
            icon = "more",
            label = "More actions for ${track.title}",
            color = HitoColors.Quiet,
            onClick = onMore
        )
    }
}

@Composable
internal fun AlbumMissingTrackRow(
    title: String,
    note: String,
    finding: Boolean,
    canAdd: Boolean,
    addEnabled: Boolean,
    onAdd: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = HitoTypography.body,
                color = HitoColors.Soft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val strokeColor = if (finding) HitoColors.Quiet else HitoColors.MissingRing
                Canvas(modifier = Modifier.size(9.dp)) {
                    drawCircle(
                        color = strokeColor,
                        style = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = if (finding) {
                                PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()), 0f)
                            } else {
                                null
                            }
                        )
                    )
                }
                Text(
                    text = if (finding) "Finding audio…" else note,
                    style = HitoTypography.small,
                    color = if (finding) HitoColors.Quiet else HitoColors.Missing,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (finding) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = HitoColors.Soft,
                    strokeWidth = 2.dp
                )
            }
        } else if (canAdd) {
            HitoIconButton(
                icon = "plus",
                label = "Add $title to your library",
                glyph = 16.dp,
                color = if (addEnabled) HitoColors.Soft else HitoColors.Quiet,
                onClick = { if (addEnabled) onAdd() }
            )
        }
    }
}

@Composable
private fun AlbumProgressLine(owned: Int, total: Int) {
    val fraction = if (total == 0) 0f else (owned.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(140.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(HitoColors.Line)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(HitoColors.Text)
            )
        }
        Text(
            text = "$owned of $total in your library",
            style = HitoTypography.small.tnum(),
            color = HitoColors.Soft
        )
    }
}

@Composable
private fun AddOthersButton(
    count: Int,
    busy: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .border(1.dp, HitoColors.Line, CircleShape)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = HitoColors.Soft,
                strokeWidth = 2.dp
            )
        } else {
            HitoIcon(
                name = "plus",
                size = 16.dp,
                tint = HitoColors.Text
            )
        }
        Text(
            text = if (busy) "Adding…" else "Add the other $count",
            style = HitoTypography.bodyStrong.tnum(),
            color = HitoColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
