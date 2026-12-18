package app.hito.android.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.components.FallbackCover
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.detail.ArtistSheet
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.catalog.ArtistGroups
import app.hito.kit.catalog.ArtistPage
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.Playlists
import app.hito.kit.catalog.delete
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.FeaturedItem
import app.hito.kit.library.Genre
import app.hito.kit.library.Genres
import app.hito.kit.library.ItemAction
import app.hito.kit.library.ItemMenu
import app.hito.kit.library.Library
import app.hito.kit.library.RadioArtist
import app.hito.kit.library.Track
import app.hito.kit.playback.PlayerRoute
import app.hito.kit.playback.PlayerRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class ItemMenuPreviewData(
    val path: List<String>?,
    val title: String,
    val detail: String?,
    val mark: String = "note",
    val round: Boolean = false
)

data class CollectionMenuRequest(
    val title: String,
    val preview: ItemMenuPreviewData,
    val loadTracks: suspend (HitoAPI) -> List<Track>
)

fun artistCollectionMenuRequest(artist: Artist, detail: String = artist.countLabel): CollectionMenuRequest =
    CollectionMenuRequest(
        title = artist.name,
        preview = ItemMenuPreviewData(
            path = null,
            title = artist.name,
            detail = detail,
            mark = "person",
            round = true
        ),
        loadTracks = { api -> ArtistPage(api).load(artist.id).tracks }
    )

fun artistGroupCollectionMenuRequest(group: ArtistGroup): CollectionMenuRequest =
    CollectionMenuRequest(
        title = group.name,
        preview = ItemMenuPreviewData(
            path = group.artworkPath,
            title = group.name,
            detail = null,
            mark = "person",
            round = true
        ),
        loadTracks = { api -> ArtistGroups(api).detail(group.id).tracks }
    )

fun genreCollectionMenuRequest(genre: Genre): CollectionMenuRequest =
    CollectionMenuRequest(
        title = genre.title,
        preview = ItemMenuPreviewData(
            path = null,
            title = genre.title,
            detail = genre.count
        ),
        loadTracks = { api -> Genres(api).detail(genre.key).tracks }
    )

fun likedCollectionMenuRequest(title: String = "Liked tracks"): CollectionMenuRequest =
    CollectionMenuRequest(
        title = title,
        preview = ItemMenuPreviewData(
            path = null,
            title = title,
            detail = null,
            mark = "heart-filled"
        ),
        loadTracks = { api -> Library(api).tracks(offset = 0, liked = true).items }
    )

@Composable
fun ItemMenuPreview(
    preview: ItemMenuPreviewData,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (preview.path != null) {
            Cover(
                path = preview.path,
                size = 52.dp,
                radius = 8.dp,
                mark = preview.mark,
                round = preview.round
            )
        } else {
            FallbackCover(
                size = 52.dp,
                radius = 8.dp,
                mark = preview.mark,
                round = preview.round
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = preview.title,
                style = HitoTypography.bodyStrong,
                color = HitoColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (preview.detail != null) {
                Text(
                    text = preview.detail,
                    style = HitoTypography.small,
                    color = HitoColors.Quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemMenuSheet(
    preview: ItemMenuPreviewData,
    actions: List<ItemAction>,
    onDismiss: () -> Unit,
    disabledActions: Set<ItemAction> = emptySet(),
    onAction: (ItemAction) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Field,
        contentColor = HitoColors.Text,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Line)
                    .clearAndSetSemantics {}
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp)
        ) {
            ItemMenuPreview(preview = preview)
            HorizontalDivider(color = HitoColors.BarLine)
            Spacer(modifier = Modifier.height(4.dp))
            actions.forEach { action ->
                val enabled = action !in disabledActions
                val tint = when {
                    !enabled -> HitoColors.Quiet
                    action.isDestructive -> HitoColors.Danger
                    else -> HitoColors.Text
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClick = {
                                onDismiss()
                                onAction(action)
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .semantics {
                            contentDescription = action.title
                            if (!enabled) disabled()
                        },
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HitoIcon(
                        name = iconForAction(action),
                        size = 20.dp,
                        tint = if (enabled) tint else HitoColors.Quiet
                    )
                    Text(
                        text = action.title,
                        style = HitoTypography.bodyMedium,
                        color = tint
                    )
                }
            }
        }
    }
}

@Composable
fun TrackItemMenuSheet(
    track: Track?,
    onDismiss: () -> Unit,
    extra: List<ItemAction> = emptyList(),
    onAction: (ItemAction) -> Unit = {}
) {
    val activeTrack = track ?: return
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val retries by model.artworkRetries.collectAsState()
    val unavailable by retries.unavailable.collectAsState()
    val likedIds = player?.likedIds?.collectAsState()?.value ?: emptySet()
    val unlikedIds = player?.unlikedIds?.collectAsState()?.value ?: emptySet()

    val liked: Boolean? = if (player != null) {
        likedIds.contains(activeTrack.id) || (activeTrack.liked && !unlikedIds.contains(activeTrack.id))
    } else {
        null
    }
    val artworkMissing = remember(activeTrack.artworkPath, unavailable) {
        retries.isMissing(activeTrack.artworkPath)
    }
    val actions = remember(activeTrack, liked, artworkMissing, extra) {
        ItemMenu.track(activeTrack, liked = liked, artworkMissing = artworkMissing) + extra
    }

    ItemMenuSheet(
        preview = ItemMenuPreviewData(
            path = activeTrack.artworkPath,
            title = activeTrack.title,
            detail = activeTrack.artist
        ),
        actions = actions,
        onDismiss = onDismiss
    ) { action ->
        when (action) {
            ItemAction.DETAILS,
            ItemAction.FIND_AUDIO,
            ItemAction.FIX_SOURCE -> navigator.navigate(HitoRoute.TrackDetail(activeTrack))
            ItemAction.PLAY_NEXT -> player?.playNext(activeTrack)
            ItemAction.LIKE,
            ItemAction.UNLIKE -> player?.toggleLike(activeTrack)
            ItemAction.RETRY_ARTWORK -> retries.retry(activeTrack.artworkPath)
            else -> onAction(action)
        }
    }
}

@Composable
fun AlbumItemMenuSheet(
    album: Album?,
    onDismiss: () -> Unit,
    onChooseArtist: ((recordingId: String, credit: String?) -> Unit)? = null,
    onAction: ((ItemAction) -> Unit)? = null
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val retries by model.artworkRetries.collectAsState()
    val unavailable by retries.unavailable.collectAsState()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    var choosingArtist by remember { mutableStateOf<Pair<String, String?>?>(null) }

    if (album != null) {
        val artworkMissing = remember(album.artworkPath, unavailable) {
            retries.isMissing(album.artworkPath)
        }
        val actions = remember(album.id, artworkMissing) {
            ItemMenu.album(artworkMissing = artworkMissing)
        }
        ItemMenuSheet(
            preview = ItemMenuPreviewData(
                path = album.artworkPath,
                title = album.title,
                detail = album.credit
            ),
            actions = actions,
            onDismiss = onDismiss
        ) { action ->
            if (onAction != null) {
                onAction(action)
                return@ItemMenuSheet
            }
            if (action == ItemAction.RETRY_ARTWORK) {
                retries.retry(album.artworkPath)
                return@ItemMenuSheet
            }
            val api = model.api.value ?: return@ItemMenuSheet
            scope.launch {
                try {
                    val detail = Library(api).album(album.id)
                    val first = detail.tracks.firstOrNull()
                    if (first == null) {
                        problem = "${album.title} has no tracks in your library."
                        return@launch
                    }
                    when (action) {
                        ItemAction.PLAY -> player?.play(detail.tracks, at = 0, from = album.title)
                        ItemAction.PLAY_NEXT -> detail.tracks.forEach { player?.playNext(it) }
                        ItemAction.CHOOSE_ARTIST -> {
                            if (onChooseArtist != null) {
                                onChooseArtist(first.id, detail.album.credit)
                            } else {
                                choosingArtist = first.id to detail.album.credit
                            }
                        }
                        else -> Unit
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    problem = "${album.title} didn't load. Try again."
                    model.handle(error)
                }
            }
        }
    }

    val artistChoice = choosingArtist
    if (artistChoice != null) {
        ArtistSheet(
            recordingId = artistChoice.first,
            credit = artistChoice.second,
            onDismiss = { choosingArtist = null },
            onChosen = { choosingArtist = null }
        )
    }

    ProblemAlertDialog(
        message = problem,
        onDismiss = { problem = null }
    )
}

@Composable
fun PlaylistItemMenuSheet(
    playlist: Playlist?,
    onDismiss: () -> Unit,
    ready: Int? = null,
    editsHere: Boolean = false,
    onChanged: () -> Unit = {},
    onEdit: (() -> Unit)? = null
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val retries by model.artworkRetries.collectAsState()
    val unavailable by retries.unavailable.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmingDelete by remember { mutableStateOf<Playlist?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    if (playlist != null) {
        val artworkMissing = remember(playlist.artworkPath, unavailable) {
            retries.isMissing(playlist.artworkPath)
        }
        val actions = remember(playlist, ready, artworkMissing) {
            ItemMenu.playlist(playlist = playlist, ready = ready, artworkMissing = artworkMissing)
        }
        ItemMenuSheet(
            preview = ItemMenuPreviewData(
                path = playlist.artworkPath,
                title = playlist.name,
                detail = if (playlist.kind == Playlist.Kind.FOLLOWED) "Followed playlist" else "Playlist",
                mark = "playlist"
            ),
            actions = actions,
            onDismiss = onDismiss
        ) { action ->
            when (action) {
                ItemAction.EDIT -> {
                    if (editsHere && onEdit != null) {
                        onEdit()
                    } else {
                        navigator.navigate(HitoRoute.PlaylistDetail(playlist, editing = true))
                    }
                }
                ItemAction.RETRY_ARTWORK -> retries.retry(playlist.artworkPath)
                ItemAction.DELETE -> confirmingDelete = playlist
                ItemAction.PLAY,
                ItemAction.PLAY_NEXT -> {
                    val api = model.api.value ?: return@ItemMenuSheet
                    scope.launch {
                        try {
                            val playable = Playlists(api).detail(playlist.id).tracks.filter { it.isPlayable }
                            if (playable.isEmpty()) {
                                problem = "No tracks in ${playlist.name} are ready to play yet."
                                return@launch
                            }
                            if (action == ItemAction.PLAY_NEXT) {
                                playable.forEach { player?.playNext(it) }
                            } else {
                                player?.play(playable, at = 0, from = playlist.name)
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            problem = "${playlist.name} didn't load. Try again."
                            model.handle(error)
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    val pendingDelete = confirmingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = null },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Delete ${pendingDelete.name}?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = playlistDeleteMessage(pendingDelete),
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = null
                        val sync = model.accountSync ?: return@TextButton
                        scope.launch {
                            try {
                                Playlists(sync.api).delete(pendingDelete.id, device = sync.device)
                                onChanged()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                problem = "The playlist wasn't deleted. Try again."
                                model.handle(error)
                            }
                        }
                    }
                ) {
                    Text(
                        text = "Delete playlist",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = null }) {
                    Text(
                        text = "Cancel",
                        style = HitoTypography.smallMedium,
                        color = HitoColors.Soft
                    )
                }
            }
        )
    }

    ProblemAlertDialog(
        message = problem,
        onDismiss = { problem = null }
    )
}

fun playlistDeleteMessage(playlist: Playlist): String =
    if (playlist.kind == Playlist.Kind.FOLLOWED) {
        "The playlist and its updates are removed from your account. The tracks stay in your library."
    } else {
        "The playlist is removed from your account. The tracks stay in your library."
    }

@Composable
fun CollectionItemMenuSheet(
    request: CollectionMenuRequest?,
    onDismiss: () -> Unit
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }

    if (request != null) {
        ItemMenuSheet(
            preview = request.preview,
            actions = ItemMenu.collection,
            onDismiss = onDismiss
        ) { action ->
            val api = model.api.value ?: return@ItemMenuSheet
            val shuffled = action == ItemAction.SHUFFLE
            scope.launch {
                try {
                    val found = request.loadTracks(api)
                    if (found.isEmpty()) {
                        problem = "${request.title} has no tracks to play."
                        return@launch
                    }
                    player?.play(
                        tracks = if (shuffled) found.shuffled() else found,
                        at = 0,
                        from = request.title
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    problem = "${request.title} didn't load. Try again."
                    model.handle(error)
                }
            }
        }
    }

    ProblemAlertDialog(
        message = problem,
        onDismiss = { problem = null }
    )
}

@Composable
fun QueueItemMenuSheet(
    track: Track?,
    among: List<Track>,
    onDismiss: () -> Unit
) {
    val activeTrack = track ?: return
    val player = LocalHitoPlayer.current ?: return
    val disabled = buildSet {
        if (among.firstOrNull()?.id == activeTrack.id) add(ItemAction.MOVE_UP)
        if (among.lastOrNull()?.id == activeTrack.id) add(ItemAction.MOVE_DOWN)
    }
    ItemMenuSheet(
        preview = ItemMenuPreviewData(
            path = activeTrack.artworkPath,
            title = activeTrack.title,
            detail = activeTrack.artist
        ),
        actions = ItemMenu.queued,
        onDismiss = onDismiss,
        disabledActions = disabled
    ) { action ->
        when (action) {
            ItemAction.MOVE_UP -> player.move(upcomingId = activeTrack.id, byOffset = -1)
            ItemAction.MOVE_DOWN -> player.move(upcomingId = activeTrack.id, byOffset = 1)
            ItemAction.REMOVE_FROM_QUEUE -> player.remove(upcoming = activeTrack)
            else -> Unit
        }
    }
}

@Composable
fun RadioItemMenuSheet(
    artist: RadioArtist?,
    onDismiss: () -> Unit,
    busy: Boolean = false,
    onStartRadio: (RadioArtist) -> Unit
) {
    val activeArtist = artist ?: return
    val countText = "${activeArtist.tracks} ${if (activeArtist.tracks == 1) "track" else "tracks"} in your library"
    ItemMenuSheet(
        preview = ItemMenuPreviewData(
            path = activeArtist.artworkPath,
            title = "${activeArtist.name} radio",
            detail = countText,
            mark = "person",
            round = true
        ),
        actions = ItemMenu.radio,
        onDismiss = onDismiss,
        disabledActions = if (busy) setOf(ItemAction.START_RADIO) else emptySet()
    ) {
        onStartRadio(activeArtist)
    }
}

@Composable
fun FeaturedItemMenuSheet(
    item: FeaturedItem?,
    onDismiss: () -> Unit,
    onPlay: (FeaturedItem) -> Unit,
    onOpen: (FeaturedItem) -> Unit
) {
    val activeItem = item ?: return
    ItemMenuSheet(
        preview = ItemMenuPreviewData(
            path = null,
            title = activeItem.title,
            detail = activeItem.detail,
            mark = "playlist"
        ),
        actions = ItemMenu.featured,
        onDismiss = onDismiss
    ) { action ->
        if (action == ItemAction.PLAY) {
            onPlay(activeItem)
        } else {
            onOpen(activeItem)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoToMenuSheet(
    routes: PlayerRoutes?,
    onDismiss: () -> Unit,
    onGo: (PlayerRoute) -> Unit,
    track: Track? = null
) {
    val activeRoutes = routes ?: return
    val playlistRoute = activeRoutes.playingFrom as? PlayerRoute.PlaylistRoute
    if (activeRoutes.artists.isEmpty() && activeRoutes.album == null && playlistRoute == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Field,
        contentColor = HitoColors.Text,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Line)
                    .clearAndSetSemantics {}
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp)
        ) {
            if (track != null) {
                ItemMenuPreview(
                    preview = ItemMenuPreviewData(
                        path = track.artworkPath,
                        title = track.title,
                        detail = track.artist
                    )
                )
                HorizontalDivider(color = HitoColors.BarLine)
                Spacer(modifier = Modifier.height(4.dp))
            }
            activeRoutes.artists.forEach { artistRoute ->
                val label = if (activeRoutes.artists.size > 1) {
                    "Go to ${artistRoute.title}"
                } else {
                    "Go to artist"
                }
                GoToSheetRow(
                    icon = "person",
                    label = label,
                    onClick = {
                        onDismiss()
                        onGo(artistRoute)
                    }
                )
            }
            val albumRoute = activeRoutes.album
            if (albumRoute != null) {
                GoToSheetRow(
                    icon = "note",
                    label = "Go to album",
                    onClick = {
                        onDismiss()
                        onGo(albumRoute)
                    }
                )
            }
            if (playlistRoute != null) {
                GoToSheetRow(
                    icon = "playlist",
                    label = "Go to playlist",
                    onClick = {
                        onDismiss()
                        onGo(playlistRoute)
                    }
                )
            }
        }
    }
}

@Composable
private fun GoToSheetRow(
    icon: String,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HitoIcon(name = icon, size = 20.dp, tint = HitoColors.Text)
        Text(
            text = label,
            style = HitoTypography.bodyMedium,
            color = HitoColors.Text
        )
    }
}

@Composable
fun ProblemAlertDialog(
    message: String?,
    onDismiss: () -> Unit
) {
    if (message == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HitoColors.Field,
        titleContentColor = HitoColors.Text,
        textContentColor = HitoColors.Soft,
        title = {
            Text(
                text = message,
                style = HitoTypography.body
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "OK",
                    style = HitoTypography.smallStrong,
                    color = HitoColors.Focus
                )
            }
        }
    )
}

private fun iconForAction(action: ItemAction): String = when (action) {
    ItemAction.PLAY,
    ItemAction.START_RADIO -> "play"
    ItemAction.SHUFFLE -> "shuffle"
    ItemAction.PLAY_NEXT -> "next"
    ItemAction.OPEN,
    ItemAction.DETAILS -> "chevron-right"
    ItemAction.FIND_AUDIO,
    ItemAction.FIX_SOURCE -> "search"
    ItemAction.LIKE -> "heart"
    ItemAction.UNLIKE -> "heart-filled"
    ItemAction.CHOOSE_ARTIST -> "person"
    ItemAction.EDIT -> "more"
    ItemAction.MOVE_UP -> "arrow-up"
    ItemAction.MOVE_DOWN -> "chevron-down"
    ItemAction.SELECT -> "check"
    ItemAction.RETRY_ARTWORK -> "repeat"
    ItemAction.REMOVE_FROM_QUEUE,
    ItemAction.REMOVE_FROM_PLAYLIST,
    ItemAction.DELETE -> "close"
}
