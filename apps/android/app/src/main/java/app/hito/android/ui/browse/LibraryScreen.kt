package app.hito.android.ui.browse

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LibraryRow
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.core.SettingsPage
import app.hito.android.core.TrackList
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.detail.AudiobooksSection
import app.hito.android.ui.detail.PodcastsSection
import app.hito.android.ui.settings.ImportSheet
import app.hito.android.ui.settings.ReviewQueueButton
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.catalog.ArtistGroups
import app.hito.kit.catalog.ArtistPage
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.Playlists
import app.hito.kit.catalog.create
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.Availability
import app.hito.kit.library.ItemAction
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import app.hito.kit.library.TrackSort
import app.hito.kit.playback.ListeningHistory
import app.hito.kit.playback.Playback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class LibrarySection(val title: String) {
    Tracks("Tracks"),
    Albums("Albums"),
    Artists("Artists"),
    Playlists("Playlists"),
    Podcasts("Podcasts"),
    Audiobooks("Audiobooks"),
    Liked("Liked tracks"),
    History("History")
}

enum class TrackShown {
    All,
    Ready,
    NoSource;

    val availability: Availability?
        get() = when (this) {
            All -> null
            Ready -> Availability.PLAYABLE
            NoSource -> Availability.NO_SOURCE
        }

    val label: String
        get() = availability?.label ?: "All"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    active: Boolean = true,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    var section by remember { mutableStateOf(LibrarySection.Tracks) }
    val tracks = remember { FeedState<Track> { it.id } }
    val likedTracks = remember { FeedState<Track> { it.id } }
    val albums = remember { FeedState<Album> { it.id } }
    val artists = remember { FeedState<Artist> { it.id } }
    val chosen = remember { FeedState<ArtistGroup> { it.id } }
    var playlists by remember { mutableStateOf<List<Playlist>?>(null) }
    var playlistsFailed by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(TrackShown.All) }
    var filtersSupported by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(TrackSort.RECENT) }
    var filtering by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var finding by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var loadedFilterKey by remember { mutableStateOf<Pair<TrackSort, TrackShown>?>(null) }

    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var menuTrackSelectable by remember { mutableStateOf(false) }
    var menuAlbum by remember { mutableStateOf<Album?>(null) }
    var menuPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var menuCollection by remember { mutableStateOf<CollectionMenuRequest?>(null) }

    val activeFilters = (if (sort == TrackSort.RECENT) 0 else 1) + (if (shown == TrackShown.All) 0 else 1)

    fun reloadTracks() {
        val currentApi = api ?: return
        val library = Library(currentApi)
        val activeSort = sort
        val availability = shown.availability
        loadedFilterKey = activeSort to shown
        tracks.reset {
            library.tracks(offset = it, sort = activeSort, availability = availability)
        }
    }

    fun reloadLiked() {
        val currentApi = api ?: return
        val library = Library(currentApi)
        likedTracks.reset { library.tracks(offset = it, liked = true) }
    }

    suspend fun loadPlaylists() {
        val currentApi = api ?: return
        playlistsFailed = false
        try {
            playlists = Playlists(currentApi).list()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            playlistsFailed = true
            model.handle(error)
        }
    }

    suspend fun reloadAllSuspending() {
        val currentApi = api ?: return
        val library = Library(currentApi)
        reloadTracks()
        reloadLiked()
        albums.reset { library.albums(offset = it) }
        artists.reset { library.artists(offset = it) }
        chosen.reset { ArtistGroups(currentApi).chosen(offset = it) }
        coroutineScope {
            val tracksJob = async { tracks.more(model) }
            val albumsJob = async { albums.more(model) }
            val artistsJob = async { artists.more(model) }
            val chosenJob = async { chosen.more(model) }
            val playlistsJob = async { loadPlaylists() }
            val likedJob = if (section == LibrarySection.Liked) async { likedTracks.more(model) } else null
            tracksJob.await()
            albumsJob.await()
            artistsJob.await()
            chosenJob.await()
            playlistsJob.await()
            likedJob?.await()
        }
        filtersSupported = try {
            library.filtersByAvailability()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            filtersSupported
        }
    }

    fun reloadAll() {
        val currentApi = api ?: return
        val library = Library(currentApi)
        reloadTracks()
        reloadLiked()
        albums.reset { library.albums(offset = it) }
        artists.reset { library.artists(offset = it) }
        chosen.reset { ArtistGroups(currentApi).chosen(offset = it) }
        scope.launch { loadPlaylists() }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, api) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                api != null &&
                tracks.isEmpty &&
                !tracks.loading
            ) {
                reloadAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(active, api) {
        if (active && api != null && tracks.isEmpty && !tracks.loading) {
            reloadAll()
        }
    }

    LaunchedEffect(api) {
        val currentApi = api ?: return@LaunchedEffect
        if (tracks.total == null && albums.total == null) {
            reloadAll()
        } else if (section == LibrarySection.Playlists) {
            loadPlaylists()
        }
        filtersSupported = try {
            Library(currentApi).filtersByAvailability()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
    }

    LaunchedEffect(sort, shown, api) {
        val key = sort to shown
        if (api != null && loadedFilterKey != null && loadedFilterKey != key) {
            reloadTracks()
        }
    }

    LaunchedEffect(section) {
        selected = null
        when (section) {
            LibrarySection.Tracks -> if (tracks.isEmpty && !tracks.loading && api != null) reloadAll()
            LibrarySection.Albums -> if (albums.isEmpty && !albums.loading && api != null) reloadAll()
            LibrarySection.Artists -> if (artists.isEmpty && !artists.loading && api != null) reloadAll()
            LibrarySection.Playlists -> loadPlaylists()
            LibrarySection.Liked -> if ((likedTracks.total == null || likedTracks.isEmpty) && !likedTracks.loading && api != null) reloadLiked()
            LibrarySection.Podcasts,
            LibrarySection.Audiobooks,
            LibrarySection.History -> Unit
        }
    }

    LaunchedEffect(selected != null) {
        if (selected != null && playlists == null) {
            loadPlaylists()
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3000L)
            notice = null
        }
    }

    fun findSelected(chosenIds: Set<String>) {
        val currentApi = api ?: return
        if (finding != null) return
        val ids = tracks.items.filter { it.id in chosenIds && it.canFind }.map { it.id }
        if (ids.isEmpty()) {
            notice = "The selected tracks already have a source."
            return
        }
        var done = 0
        finding = "Finding 1 of ${ids.size}…"
        scope.launch {
            try {
                val found = Playback(api = currentApi).find(ids) { id, result ->
                    done += 1
                    finding = if (done < ids.size) "Finding ${done + 1} of ${ids.size}…" else null
                    if (result == Playback.Finding.Found) {
                        tracks.items.firstOrNull { it.id == id }?.let { track ->
                            tracks.replace(id, track.readied())
                        }
                    }
                }
                notice = if (found == 0) {
                    "No sources found for the selected tracks."
                } else {
                    "Found sources for $found of ${ids.size}."
                }
                selected = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                notice = "The search stopped. Try again."
                model.handle(error)
            } finally {
                finding = null
            }
        }
    }

    fun queueSelected(chosenIds: Set<String>) {
        val picked = tracks.items.filter { it.id in chosenIds }
        picked.forEach { player?.playNext(it) }
        notice = "Added ${picked.size} to the queue"
        selected = null
    }

    fun addSelectedToPlaylist(chosenIds: Set<String>, playlist: Playlist) {
        val sync = model.accountSync ?: return
        val ordered = tracks.items.map { it.id }.filter { it in chosenIds }
        scope.launch {
            try {
                Playlists(api = sync.api).insert(
                    recordings = ordered,
                    into = playlist.id,
                    device = sync.device,
                    from = (System.currentTimeMillis() / 1000L).toInt().coerceAtLeast(0)
                )
                notice = "Added ${ordered.size} to ${playlist.name}"
                selected = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                notice = "${playlist.name} didn't change. Try again."
                model.handle(error)
            }
        }
    }

    fun createPlaylist() {
        val name = newName.trim()
        val sync = model.accountSync ?: return
        if (name.isEmpty()) return
        scope.launch {
            try {
                val id = Playlists(api = sync.api).create(named = name, device = sync.device)
                loadPlaylists()
                val created = playlists?.firstOrNull { it.id == id }
                    ?: Playlist(id = id, name = name, kind = Playlist.Kind.LOCAL)
                navigator.navigate(HitoRoute.PlaylistDetail(created))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice = "The playlist wasn't created. Try again."
            }
        }
    }

    val isAccessibilityScale = LocalDensity.current.fontScale >= 1.5f
    val albumColumns = if (isAccessibilityScale) 1 else 2

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    scope.launch {
                        refreshing = true
                        try {
                            reloadAllSuspending()
                        } finally {
                            refreshing = false
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Your library",
                                style = HitoTypography.title,
                                color = HitoColors.Text,
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { heading() }
                            )
                            if (section == LibrarySection.Tracks) {
                                Row(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(CircleShape)
                                        .background(HitoColors.Field)
                                        .border(
                                            width = 1.dp,
                                            color = if (activeFilters == 0) HitoColors.Line else HitoColors.Accent,
                                            shape = CircleShape
                                        )
                                        .clickable(
                                            role = Role.Button,
                                            onClick = { filtering = true }
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = if (activeFilters == 0) {
                                                "Filter and sort"
                                            } else {
                                                "Filter and sort, $activeFilters active"
                                            }
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HitoIcon(name = "filters", size = 16.dp, tint = HitoColors.Text)
                                    Text(
                                        text = if (activeFilters == 0) "Filters" else "Filters · $activeFilters",
                                        style = HitoTypography.smallMedium,
                                        color = HitoColors.Text
                                    )
                                }
                            }
                        }
                    }

                    item(key = "section_tabs") {
                        SectionTabs(
                            selection = section,
                            onSelect = { section = it }
                        )
                    }

                    when (section) {
                        LibrarySection.Tracks -> {
                            if (activeFilters > 0) {
                                item(key = "active_chips") {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (shown != TrackShown.All) {
                                            ActiveFilterChip(title = shown.label) { shown = TrackShown.All }
                                        }
                                        if (sort != TrackSort.RECENT) {
                                            ActiveFilterChip(title = "Sorted by ${sort.label.lowercase()}") {
                                                sort = TrackSort.RECENT
                                            }
                                        }
                                        TextAction(
                                            title = "Reset",
                                            horizontalPadding = 12.dp
                                        ) {
                                            shown = TrackShown.All
                                            sort = TrackSort.RECENT
                                        }
                                    }
                                }
                            }
                            if (tracks.items.isNotEmpty() && selected == null) {
                                item(key = "tracks_play_shuffle") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PlayAllButton(label = "Play") {
                                            player?.play(tracks.items, at = 0, from = "Your library")
                                        }
                                        OutlineButton(title = "Shuffle") {
                                            player?.play(tracks.items.shuffled(), at = 0, from = "Your library")
                                        }
                                    }
                                }
                            }
                            if (tracks.isEmpty) {
                                item(key = "tracks_empty") {
                                    Text(
                                        text = "No tracks yet. An administrator adds music folders in Settings.",
                                        style = HitoTypography.small,
                                        color = HitoColors.Soft,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    )
                                }
                            }
                            itemsIndexed(tracks.items, key = { _, track -> track.id }) { index, track ->
                                val activeSelected = selected
                                LibraryTrackRowItem(
                                    track = track,
                                    isCurrent = currentTrack?.id == track.id,
                                    selectedIds = activeSelected,
                                    onToggleSelect = activeSelected?.let { current ->
                                        {
                                            selected = if (track.id in current) {
                                                current - track.id
                                            } else {
                                                current + track.id
                                            }
                                        }
                                    },
                                    onPlay = { player?.play(tracks.items, at = index, from = "Your library") },
                                    onLongClick = {
                                        menuTrackSelectable = true
                                        menuTrack = track
                                    },
                                    onMoreClick = {
                                        menuTrackSelectable = true
                                        menuTrack = track
                                    },
                                    onFound = { tracks.replace(track.id, it) }
                                )
                            }
                            item(key = "tracks_footer") {
                                FeedFooter(feed = tracks)
                            }
                        }

                        LibrarySection.Albums -> {
                            if (albums.isEmpty) {
                                item(key = "albums_empty") {
                                    Text(
                                        text = "No albums yet.",
                                        style = HitoTypography.small,
                                        color = HitoColors.Soft,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    )
                                }
                            }
                            val albumRows = albums.items.chunked(albumColumns)
                            items(albumRows.size, key = { index -> "album_row_$index" }) { rowIndex ->
                                val rowAlbums = albumRows[rowIndex]
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    rowAlbums.forEach { album ->
                                        AlbumCard(
                                            album = album,
                                            onClick = { navigator.navigate(HitoRoute.AlbumDetail(album)) },
                                            onLongClick = { menuAlbum = album },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowAlbums.size < albumColumns) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            item(key = "albums_footer") {
                                FeedFooter(feed = albums)
                            }
                        }

                        LibrarySection.Artists -> {
                            item(key = "review_queue_button") {
                                ReviewQueueButton(onChanged = { reloadAll() })
                            }
                            if (artists.isEmpty && chosen.isEmpty) {
                                item(key = "artists_empty") {
                                    Text(
                                        text = "No artists yet.",
                                        style = HitoTypography.small,
                                        color = HitoColors.Soft,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    )
                                }
                            }
                            items(artists.items, key = { "artist_${it.id}" }) { artist ->
                                val detail = artistCountsLabel(artist)
                                ArtistRowItem(
                                    name = artist.name,
                                    detail = detail,
                                    onClick = { navigator.navigate(HitoRoute.ArtistDetail(artist)) },
                                    onLongClick = {
                                        menuCollection = artistCollectionMenuRequest(artist, detail = detail)
                                    }
                                )
                            }
                            item(key = "artists_footer") {
                                FeedFooter(feed = artists)
                            }
                            if (!artists.hasMore) {
                                if (chosen.items.isNotEmpty()) {
                                    item(key = "chosen_heading") {
                                        Text(
                                            text = "Chosen artists",
                                            style = HitoTypography.section,
                                            color = HitoColors.Text,
                                            modifier = Modifier
                                                .padding(top = 12.dp)
                                                .semantics { heading() }
                                        )
                                    }
                                }
                                items(chosen.items, key = { "chosen_${it.id}" }) { group ->
                                    ArtistRowItem(
                                        name = group.name,
                                        detail = ArtistPage.counts(
                                            tracks = group.recordingCount,
                                            albums = group.releaseCount,
                                            featured = 0
                                        ),
                                        onClick = { navigator.navigate(HitoRoute.ArtistGroupDetail(group)) },
                                        onLongClick = {
                                            menuCollection = artistGroupCollectionMenuRequest(group)
                                        }
                                    )
                                }
                                item(key = "chosen_footer") {
                                    FeedFooter(feed = chosen)
                                }
                            }
                        }

                        LibrarySection.Playlists -> {
                            item(key = "new_playlist") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 60.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button) {
                                            newName = ""
                                            naming = true
                                        }
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(HitoColors.Tile),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        HitoIcon(name = "plus", size = 20.dp, tint = HitoColors.Focus)
                                    }
                                    Text(
                                        text = "New playlist",
                                        style = HitoTypography.bodyMedium,
                                        color = HitoColors.Text
                                    )
                                }
                            }
                            item(key = "import_playlist") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 60.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button) { importing = true }
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(HitoColors.Tile),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        HitoIcon(name = "link", size = 20.dp, tint = HitoColors.Focus)
                                    }
                                    Text(
                                        text = "Import a playlist from a link",
                                        style = HitoTypography.bodyMedium,
                                        color = HitoColors.Text
                                    )
                                }
                            }

                            val loadedPlaylists = playlists
                            when {
                                loadedPlaylists != null -> {
                                    if (loadedPlaylists.isEmpty()) {
                                        item(key = "playlists_empty") {
                                            Text(
                                                text = "No playlists yet. Make one, or import one from a link.",
                                                style = HitoTypography.small,
                                                color = HitoColors.Soft,
                                                modifier = Modifier.padding(vertical = 12.dp)
                                            )
                                        }
                                    }
                                    items(loadedPlaylists, key = { it.id }) { playlist ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 60.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .combinedClickable(
                                                    onClick = { navigator.navigate(HitoRoute.PlaylistDetail(playlist)) },
                                                    onLongClick = { menuPlaylist = playlist }
                                                )
                                                .padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Cover(
                                                path = playlist.artworkPath,
                                                size = 44.dp,
                                                mark = "playlist"
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = playlist.name,
                                                    style = HitoTypography.body,
                                                    color = HitoColors.Text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = if (playlist.kind == Playlist.Kind.FOLLOWED) "Followed playlist" else "Playlist",
                                                    style = HitoTypography.small,
                                                    color = HitoColors.Quiet
                                                )
                                            }
                                            HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
                                        }
                                    }
                                }
                                playlistsFailed -> {
                                    item(key = "playlists_failed") {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Playlists didn't load.",
                                                style = HitoTypography.small,
                                                color = HitoColors.Soft
                                            )
                                            TextAction(title = "Try again") {
                                                scope.launch { loadPlaylists() }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    item(key = "playlists_loading") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 60.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                color = HitoColors.Soft,
                                                strokeWidth = 2.5.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        LibrarySection.Podcasts -> {
                            item(key = "podcasts_section") {
                                PodcastsSection()
                            }
                        }

                        LibrarySection.Audiobooks -> {
                            item(key = "audiobooks_section") {
                                AudiobooksSection()
                            }
                        }

                        LibrarySection.Liked -> {
                            if (likedTracks.items.isNotEmpty()) {
                                item(key = "liked_play_shuffle") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PlayAllButton(label = "Play") {
                                            player?.play(likedTracks.items, at = 0, from = "Liked tracks")
                                        }
                                        OutlineButton(title = "Shuffle") {
                                            player?.play(likedTracks.items.shuffled(), at = 0, from = "Liked tracks")
                                        }
                                    }
                                }
                            }
                            if (likedTracks.isEmpty) {
                                item(key = "liked_empty") {
                                    Text(
                                        text = TrackList.Liked.empty,
                                        style = HitoTypography.small,
                                        color = HitoColors.Soft,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    )
                                }
                            }
                            itemsIndexed(likedTracks.items, key = { _, track -> "liked_${track.id}" }) { index, track ->
                                LibraryTrackRowItem(
                                    track = track,
                                    isCurrent = currentTrack?.id == track.id,
                                    selectedIds = null,
                                    onPlay = { player?.play(likedTracks.items, at = index, from = "Liked tracks") },
                                    onLongClick = {
                                        menuTrackSelectable = false
                                        menuTrack = track
                                    },
                                    onMoreClick = {
                                        menuTrackSelectable = false
                                        menuTrack = track
                                    },
                                    onFound = { likedTracks.replace(track.id, it) }
                                )
                            }
                            item(key = "liked_footer") {
                                FeedFooter(feed = likedTracks)
                            }
                        }

                        LibrarySection.History -> {
                            item(key = "history_section") {
                                HistorySection(
                                    onMenuTrack = {
                                        menuTrackSelectable = false
                                        menuTrack = it
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val chosenIds = selected
            val currentNotice = notice
            if (chosenIds != null) {
                SelectionBar(
                    count = chosenIds.size,
                    loaded = tracks.items.size,
                    playlists = (playlists ?: emptyList()).filter { it.kind == Playlist.Kind.LOCAL },
                    finding = finding,
                    onSelectLoaded = { selected = tracks.items.map { it.id }.toSet() },
                    onFind = { findSelected(chosenIds) },
                    onQueue = { queueSelected(chosenIds) },
                    onAdd = { playlist -> addSelectedToPlaylist(chosenIds, playlist) },
                    onClose = { selected = null }
                )
            } else if (currentNotice != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .background(HitoColors.Raised)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = currentNotice,
                        style = HitoTypography.small,
                        color = HitoColors.Text
                    )
                }
            }
        }
    }

    if (filtering) {
        FilterSheet(
            sort = sort,
            onSortChange = { sort = it },
            shown = shown,
            onShownChange = { shown = it },
            filtersSupported = filtersSupported,
            total = if (tracks.unsupported == null) tracks.total else null,
            onDismiss = { filtering = false }
        )
    }

    if (importing) {
        ImportSheet(
            onDismiss = { importing = false },
            onAdded = { id ->
                importing = false
                scope.launch {
                    loadPlaylists()
                    playlists?.firstOrNull { it.id == id }?.let {
                        navigator.navigate(HitoRoute.PlaylistDetail(it))
                    }
                }
            }
        )
    }

    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Text,
            title = {
                Text(
                    text = "New playlist",
                    style = HitoTypography.heading
                )
            },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = {
                        Text(
                            text = "Give it a name",
                            style = HitoTypography.body,
                            color = HitoColors.Quiet
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = HitoColors.Text,
                        unfocusedTextColor = HitoColors.Text,
                        focusedBorderColor = HitoColors.Focus,
                        unfocusedBorderColor = HitoColors.Line,
                        cursorColor = HitoColors.Focus
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        naming = false
                        createPlaylist()
                    },
                    enabled = newName.trim().isNotEmpty()
                ) {
                    Text(
                        text = "Create",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Focus
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { naming = false }) {
                    Text(
                        text = "Cancel",
                        style = HitoTypography.smallMedium,
                        color = HitoColors.Soft
                    )
                }
            }
        )
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null },
        extra = if (menuTrackSelectable) listOf(ItemAction.SELECT) else emptyList(),
        onAction = { action ->
            if (action == ItemAction.SELECT) {
                menuTrack?.let { selected = setOf(it.id) }
            }
        }
    )
    AlbumItemMenuSheet(
        album = menuAlbum,
        onDismiss = { menuAlbum = null }
    )
    PlaylistItemMenuSheet(
        playlist = menuPlaylist,
        onDismiss = { menuPlaylist = null },
        onChanged = { scope.launch { loadPlaylists() } }
    )
    CollectionItemMenuSheet(
        request = menuCollection,
        onDismiss = { menuCollection = null }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackListScreen(
    list: TrackList,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val api by model.api.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val feed = remember(list) { FeedState<Track> { it.id } }
    var menuTrack by remember { mutableStateOf<Track?>(null) }

    LaunchedEffect(list, api) {
        val currentApi = api ?: return@LaunchedEffect
        if (feed.total == null) {
            val library = Library(currentApi)
            feed.reset { list.page(library, it) }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "title") {
            Text(
                text = list.title,
                style = HitoTypography.title,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
        }
        val total = feed.total
        if (total != null && total > 0 && feed.items.isNotEmpty()) {
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayAllButton(label = "Play") {
                        player?.play(feed.items, at = 0, from = list.title)
                    }
                    OutlineButton(title = "Shuffle") {
                        player?.play(feed.items.shuffled(), at = 0, from = list.title)
                    }
                }
            }
        }
        if (feed.isEmpty) {
            item(key = "empty") {
                Text(
                    text = list.empty,
                    style = HitoTypography.small,
                    color = HitoColors.Soft,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
        itemsIndexed(feed.items, key = { _, track -> track.id }) { index, track ->
            LibraryTrackRowItem(
                track = track,
                isCurrent = currentTrack?.id == track.id,
                selectedIds = null,
                onPlay = { player?.play(feed.items, at = index, from = list.title) },
                onLongClick = { menuTrack = track },
                onMoreClick = { menuTrack = track },
                onFound = { feed.replace(track.id, it) }
            )
        }
        item(key = "footer") {
            FeedFooter(feed = feed)
        }
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )
}

@Composable
private fun SectionTabs(
    selection: LibrarySection,
    onSelect: (LibrarySection) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(LibrarySection.entries, key = { it.name }) { item ->
                val current = item == selection
                Column(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clickable(role = Role.Tab) { onSelect(item) }
                        .padding(horizontal = 12.dp)
                        .semantics { selected = current },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = item.title,
                        style = if (current) HitoTypography.bodyBold else HitoTypography.bodyMedium,
                        color = if (current) HitoColors.Text else HitoColors.Quiet,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(2.dp)
                            .background(if (current) HitoColors.Accent else Color.Transparent)
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(HitoColors.BarLine)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistRowItem(
    name: String,
    detail: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(HitoColors.Tile)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(name = "person", size = 20.dp, tint = HitoColors.CoverMark)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = HitoTypography.body,
                color = HitoColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistorySection(
    onMenuTrack: (Track) -> Unit
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    var found by remember { mutableStateOf<ListeningHistory.Found?>(null) }
    var failed by remember { mutableStateOf(false) }

    suspend fun loadHistory() {
        val currentApi = api ?: return
        try {
            found = ListeningHistory(currentApi).load()
            failed = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = found == null
        }
    }

    LaunchedEffect(api) {
        if (api != null) {
            loadHistory()
        }
    }

    val loaded = found
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when {
            loaded != null -> {
                Text(
                    text = loaded.summary,
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
                val first = loaded.entries.firstOrNull()
                if (first != null) {
                    val tracks = loaded.entries.map { it.track }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayAllButton(label = "Play") {
                            player?.play(
                                tracks = tracks,
                                at = 0,
                                from = "Listening history",
                                startingAt = first.resumePosition
                            )
                        }
                        OutlineButton(title = "Shuffle") {
                            player?.play(
                                tracks = tracks.shuffled(),
                                at = 0,
                                from = "Listening history"
                            )
                        }
                    }
                }
                if (!loaded.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (loaded.entries.isEmpty()) {
                                "Listening history is paused"
                            } else {
                                "Listening history is paused, so new plays are not added."
                            },
                            style = if (loaded.entries.isEmpty()) HitoTypography.bodyStrong else HitoTypography.small,
                            color = if (loaded.entries.isEmpty()) HitoColors.Text else HitoColors.Soft
                        )
                        if (loaded.entries.isEmpty()) {
                            Text(
                                text = "New plays are not being saved. Turn history back on in Settings to see what you play here.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                        }
                        TextAction(title = "Open listening history settings") {
                            navigator.navigate(HitoRoute.Settings(SettingsPage.Privacy))
                        }
                    }
                } else if (loaded.entries.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Start listening",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Text(
                            text = "Choose music from your library to get started.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }
                val allTracks = loaded.entries.map { it.track }
                loaded.entries.forEachIndexed { index, entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = {
                                    player?.play(
                                        tracks = allTracks,
                                        at = index,
                                        from = "Listening history",
                                        startingAt = entry.resumePosition
                                    )
                                },
                                onLongClick = { onMenuTrack(entry.track) }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LibraryRow(
                            track = entry.track,
                            isCurrent = currentTrack?.id == entry.track.id,
                            modifier = Modifier.weight(1f)
                        )
                        HitoIconButton(
                            icon = "more-vertical",
                            label = "More actions for ${entry.track.title}",
                            color = HitoColors.Quiet,
                            onClick = { onMenuTrack(entry.track) }
                        )
                    }
                }
            }
            failed -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "History didn't load.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                    TextAction(title = "Try again") {
                        scope.launch { loadHistory() }
                    }
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = HitoColors.Soft,
                        strokeWidth = 2.5.dp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    sort: TrackSort,
    onSortChange: (TrackSort) -> Unit,
    shown: TrackShown,
    onShownChange: (TrackShown) -> Unit,
    filtersSupported: Boolean,
    total: Int?,
    onDismiss: () -> Unit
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
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Filter and sort",
                    style = HitoTypography.playing,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                HitoIconButton(
                    icon = "close",
                    label = "Close",
                    glyph = 18.dp,
                    onClick = onDismiss
                )
            }
            if (filtersSupported) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Availability",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TrackShown.entries.forEach { option ->
                            FilterChipPill(
                                title = option.label,
                                selected = shown == option,
                                onClick = { onShownChange(option) }
                            )
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sort",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TrackSort.entries.forEach { option ->
                        FilterChipPill(
                            title = option.label,
                            selected = sort == option,
                            onClick = { onSortChange(option) }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val showLabel = if (total != null) {
                    "Show $total ${if (total == 1) "track" else "tracks"}"
                } else {
                    "Show tracks"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Accent)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = showLabel,
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.OnAccent,
                        textAlign = TextAlign.Center
                    )
                }
                TextAction(
                    title = "Reset",
                    horizontalPadding = 8.dp
                ) {
                    onSortChange(TrackSort.RECENT)
                    onShownChange(TrackShown.All)
                }
            }
        }
    }
}

@Composable
private fun ActiveFilterChip(
    title: String,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(CircleShape)
            .background(HitoColors.Text)
            .clickable(
                role = Role.Button,
                onClickLabel = "Remove $title",
                onClick = onClear
            )
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Remove $title"
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = HitoTypography.smallMedium,
            color = HitoColors.Ground,
            maxLines = 1
        )
        HitoIcon(name = "close", size = 14.dp, tint = HitoColors.Ground)
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    loaded: Int,
    playlists: List<Playlist>,
    finding: String?,
    onSelectLoaded: () -> Unit,
    onFind: () -> Unit,
    onQueue: () -> Unit,
    onAdd: (Playlist) -> Unit,
    onClose: () -> Unit
) {
    var playlistMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Selected)
            .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)
            .semantics { contentDescription = "Selection actions" },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$count selected",
                style = HitoTypography.bodyBold,
                color = HitoColors.Text,
                modifier = Modifier.weight(1f)
            )
            if (count < loaded) {
                TextAction(
                    title = "Select the $loaded loaded",
                    color = HitoColors.SelectedAction,
                    horizontalPadding = 12.dp,
                    onClick = onSelectLoaded
                )
            }
            HitoIconButton(
                icon = "close",
                label = "Stop selecting",
                glyph = 18.dp,
                onClick = onClose
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val findEnabled = count > 0 && finding == null
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .alpha(if (finding == null) 1f else 0.6f)
                    .clip(CircleShape)
                    .background(HitoColors.Accent)
                    .clickable(
                        enabled = findEnabled,
                        role = Role.Button,
                        onClick = onFind
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = finding ?: "Find sources",
                    style = HitoTypography.smallStrong,
                    color = HitoColors.OnAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .border(1.dp, HitoColors.Text.copy(alpha = 0.35f), CircleShape)
                        .clickable(
                            enabled = count > 0,
                            role = Role.Button,
                            onClick = { playlistMenuOpen = true }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Add to playlist",
                        style = HitoTypography.smallMedium,
                        color = HitoColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DropdownMenu(
                    expanded = playlistMenuOpen,
                    onDismissRequest = { playlistMenuOpen = false },
                    containerColor = HitoColors.Menu
                ) {
                    if (playlists.isEmpty()) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "No playlists of yours yet",
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                            },
                            onClick = { playlistMenuOpen = false },
                            enabled = false
                        )
                    } else {
                        playlists.forEach { playlist ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = playlist.name,
                                        style = HitoTypography.body,
                                        color = HitoColors.Text
                                    )
                                },
                                onClick = {
                                    playlistMenuOpen = false
                                    onAdd(playlist)
                                }
                            )
                        }
                    }
                }
            }

            Box {
                HitoIconButton(
                    icon = "more",
                    label = "More actions for the selected tracks",
                    color = HitoColors.Text,
                    onClick = {
                        if (count > 0) {
                            moreMenuOpen = true
                        }
                    }
                )
                DropdownMenu(
                    expanded = moreMenuOpen,
                    onDismissRequest = { moreMenuOpen = false },
                    containerColor = HitoColors.Menu
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Add to queue",
                                style = HitoTypography.body,
                                color = HitoColors.Text
                            )
                        },
                        onClick = {
                            moreMenuOpen = false
                            onQueue()
                        }
                    )
                }
            }
        }
    }
}

private fun artistCountsLabel(artist: Artist): String {
    val trackWord = if (artist.trackCount == 1) "track" else "tracks"
    val albumWord = if (artist.albumCount == 1) "album" else "albums"
    return "${artist.trackCount} $trackWord · ${artist.albumCount} $albumWord"
}
