package app.hito.android.ui.browse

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.hito.android.core.AccountPicture
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.core.SettingsPage
import app.hito.android.core.TrackList
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.settings.ImportSheet
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.Playlists
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.HomeFeed
import app.hito.kit.library.HomeSummary
import app.hito.kit.library.Library
import app.hito.kit.library.QuickTile
import app.hito.kit.library.UnheardAlbum
import app.hito.kit.session.User
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    user: User,
    openSearch: () -> Unit,
    openDiscover: () -> Unit = {},
    openPlugins: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    val albums = remember { FeedState<Album> { it.id } }
    var importing by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<HomeSummary?>(null) }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var unready by remember { mutableStateOf<Playlists.Unready?>(null) }
    var homeFailed by remember { mutableStateOf(false) }
    var homeReady by remember { mutableStateOf(false) }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }

    var menuAlbum by remember { mutableStateOf<Album?>(null) }
    var menuPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var menuCollection by remember { mutableStateOf<CollectionMenuRequest?>(null) }

    val name = user.displayName ?: user.username
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    fun reloadAlbums() {
        val currentApi = api ?: return
        val library = Library(currentApi)
        albums.reset { library.albums(offset = it) }
    }

    suspend fun loadSummary() {
        val currentApi = api ?: return
        val lists = Playlists(currentApi)
        try {
            val (loadedSummary, newPlaylists) = coroutineScope {
                val feed = async { HomeFeed(currentApi).load() }
                val loadedLists = async { lists.list() }
                feed.await() to loadedLists.await()
            }
            summary = loadedSummary
            playlists = newPlaylists
            homeReady = true
            homeFailed = false
            val (newUnready, artistPage) = coroutineScope {
                val readiness = async { lists.leastReady(newPlaylists, checking = 4) }
                val loadedArtists = async {
                    try {
                        Library(currentApi).artists(offset = 0)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                }
                readiness.await() to loadedArtists.await()
            }
            unready = newUnready
            if (artistPage != null) {
                artists = artistPage.items.take(20)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            homeReady = true
            homeFailed = true
            model.handle(error)
        }
    }

    suspend fun loadHome(reloadingAlbums: Boolean) {
        if (reloadingAlbums || !homeReady || albums.total == null) {
            reloadAlbums()
        }
        coroutineScope {
            val albumLoad = async { albums.more(model) }
            val homeLoad = async { loadSummary() }
            albumLoad.await()
            homeLoad.await()
        }
    }

    LaunchedEffect(api) {
        if (!homeReady && api != null) {
            loadHome(reloadingAlbums = false)
        }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                try {
                    loadHome(reloadingAlbums = true)
                } finally {
                    refreshing = false
                }
            }
        },
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .statusBarsPadding()
            .clipToBounds()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$greeting, $name",
                        style = HitoTypography.title,
                        color = HitoColors.Text,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() }
                    )
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Settings for $name",
                                onClick = { navigator.navigate(HitoRoute.Settings(SettingsPage.Root)) }
                            )
                            .semantics { contentDescription = "Settings for $name" },
                        contentAlignment = Alignment.Center
                    ) {
                        AccountPicture(user = user)
                    }
                }
            }

            item(key = "search_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Field)
                        .border(1.dp, HitoColors.Line, CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Search",
                            onClick = openSearch
                        )
                        .padding(horizontal = 16.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Search"
                        },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HitoIcon(name = "search", size = 18.dp, tint = HitoColors.Quiet)
                    Text(
                        text = "Search, or paste a playlist link",
                        style = HitoTypography.body,
                        color = HitoColors.Quiet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (homeFailed) {
                item(key = "home_failed") {
                    Row(
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (summary == null) "Home didn't load." else "Home didn't refresh. This is what it showed last.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        TextAction(title = "Try again") {
                            scope.launch { loadSummary() }
                        }
                    }
                }
            }

            val currentSummary = summary
            if (!homeReady) {
                item(key = "loading") {
                    HomeLoading()
                }
            } else if (currentSummary != null && currentSummary.isEmpty(playlists)) {
                item(key = "empty") {
                    HomeEmpty(
                        admin = user.admin,
                        onChooseFolder = { navigator.navigate(HitoRoute.Settings(SettingsPage.Music)) },
                        onImportPlaylist = { importing = true },
                        onConnectService = openPlugins
                    )
                }
            } else {
                val tiles = when {
                    currentSummary != null -> currentSummary.tiles(playlists)
                    albums.items.isNotEmpty() || playlists.isNotEmpty() -> QuickTile.mixed(albums.items, playlists)
                    else -> emptyList()
                }
                if (tiles.isNotEmpty()) {
                    item(key = "jump_back_in") {
                        JumpBackIn(
                            tiles = tiles,
                            onOpenLiked = { navigator.navigate(HitoRoute.TrackListRoute(TrackList.Liked)) },
                            onMenuLiked = { menuCollection = likedCollectionMenuRequest() },
                            onOpenAlbum = { navigator.navigate(HitoRoute.AlbumDetail(it)) },
                            onMenuAlbum = { menuAlbum = it },
                            onOpenPlaylist = { navigator.navigate(HitoRoute.PlaylistDetail(it)) },
                            onMenuPlaylist = { menuPlaylist = it }
                        )
                    }
                }

                val unheard = currentSummary?.unheard?.firstOrNull()
                if (unheard != null) {
                    item(key = "unheard") {
                        UnheardCard(
                            album = unheard,
                            onOpen = { navigator.navigate(HitoRoute.AlbumDetail(unheard.album)) },
                            onLongClick = { menuAlbum = unheard.album },
                            onPlay = {
                                if (unheard.tracks.isNotEmpty()) {
                                    player?.play(unheard.tracks, at = 0, from = unheard.title)
                                }
                            }
                        )
                    }
                }

                val currentUnready = unready
                if (currentUnready != null) {
                    item(key = "unready") {
                        UnreadyBanner(
                            unready = currentUnready,
                            onClick = { navigator.navigate(HitoRoute.PlaylistDetail(currentUnready.playlist)) },
                            onLongClick = { menuPlaylist = currentUnready.playlist }
                        )
                    }
                }

                item(key = "recently_added") {
                    RecentlyAddedSection(
                        feed = albums,
                        onOpenAlbum = { navigator.navigate(HitoRoute.AlbumDetail(it)) },
                        onMenuAlbum = { menuAlbum = it }
                    )
                }

                if (currentSummary != null) {
                    item(key = "recently_played") {
                        RecentlyPlayedSection(
                            albums = currentSummary.recentAlbums,
                            onOpenAlbum = { navigator.navigate(HitoRoute.AlbumDetail(it)) },
                            onMenuAlbum = { menuAlbum = it }
                        )
                    }
                }

                if (artists.isNotEmpty()) {
                    item(key = "your_artists") {
                        YourArtistsSection(
                            artists = artists,
                            onOpenArtist = { navigator.navigate(HitoRoute.ArtistDetail(it)) },
                            onMenuArtist = { menuCollection = artistCollectionMenuRequest(it) }
                        )
                    }
                }

                item(key = "discover_link") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = openDiscover),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(color = HitoColors.Soft)) {
                                    append("Looking for something new? ")
                                }
                                withStyle(SpanStyle(color = HitoColors.Focus)) {
                                    append("Discover music from your services")
                                }
                            },
                            style = HitoTypography.small
                        )
                    }
                }
            }
        }
    }

    if (importing) {
        ImportSheet(
            onDismiss = { importing = false },
            onAdded = { id ->
                importing = false
                val currentApi = api ?: return@ImportSheet
                scope.launch {
                    val found = try {
                        Playlists(currentApi).list().firstOrNull { it.id == id }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    if (found != null) {
                        navigator.navigate(HitoRoute.PlaylistDetail(found))
                    }
                }
            }
        )
    }

    AlbumItemMenuSheet(
        album = menuAlbum,
        onDismiss = { menuAlbum = null }
    )
    PlaylistItemMenuSheet(
        playlist = menuPlaylist,
        onDismiss = { menuPlaylist = null },
        onChanged = { scope.launch { loadSummary() } }
    )
    CollectionItemMenuSheet(
        request = menuCollection,
        onDismiss = { menuCollection = null }
    )
}

@Composable
private fun HomeLoading() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Loading your library"
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = HitoColors.Soft,
            strokeWidth = 2.dp
        )
        Text(
            text = "Loading your library…",
            style = HitoTypography.small,
            color = HitoColors.Quiet
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun JumpBackIn(
    tiles: List<QuickTile>,
    onOpenLiked: () -> Unit,
    onMenuLiked: () -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onMenuAlbum: (Album) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onMenuPlaylist: (Playlist) -> Unit
) {
    val isAccessibilityScale = LocalDensity.current.fontScale >= 1.5f
    val columns = if (isAccessibilityScale) 1 else 2
    val rows = tiles.chunked(columns)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Jump back in" },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { rowTiles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTiles.forEach { tile ->
                    when (tile) {
                        is QuickTile.Liked -> {
                            QuickTileCard(
                                title = tile.title,
                                onClick = onOpenLiked,
                                onLongClick = onMenuLiked,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(HitoColors.Accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(
                                        name = "heart-filled",
                                        size = 24.dp,
                                        tint = HitoColors.OnAccent
                                    )
                                }
                            }
                        }
                        is QuickTile.AlbumTile -> {
                            QuickTileCard(
                                title = tile.album.title,
                                onClick = { onOpenAlbum(tile.album) },
                                onLongClick = { onMenuAlbum(tile.album) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Cover(
                                    path = tile.album.artworkPath,
                                    size = 56.dp,
                                    radius = 0.dp
                                )
                            }
                        }
                        is QuickTile.PlaylistTile -> {
                            QuickTileCard(
                                title = tile.playlist.name,
                                onClick = { onOpenPlaylist(tile.playlist) },
                                onLongClick = { onMenuPlaylist(tile.playlist) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(HitoColors.Tile),
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(
                                        name = "playlist",
                                        size = 24.dp,
                                        tint = HitoColors.CoverMark
                                    )
                                }
                            }
                        }
                    }
                }
                if (rowTiles.size < columns) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickTileCard(
    title: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    art: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HitoColors.Field)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        art()
        Text(
            text = title,
            style = HitoTypography.smallStrong,
            color = HitoColors.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UnheardCard(
    album: UnheardAlbum,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onPlay: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = onLongClick
                ),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Cover(path = album.album.artworkPath, size = 84.dp, radius = 10.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Unheard, near what you like",
                    style = HitoTypography.label,
                    color = HitoColors.Focus
                )
                Text(
                    text = album.headline,
                    style = HitoTypography.heading,
                    color = HitoColors.Text
                )
                Text(
                    text = album.reason,
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(HitoColors.Accent)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Play ${album.headline}",
                    onClick = onPlay
                )
                .semantics { contentDescription = "Play ${album.headline}" },
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(
                name = "play",
                size = 18.dp,
                tint = HitoColors.OnAccent
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UnreadyBanner(
    unready: Playlists.Unready,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val countWord = if (unready.unready == 1) "track" else "tracks"
    val verb = if (unready.unready == 1) "isn't" else "aren't"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, HitoColors.BarLine, RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "${unready.unready} $countWord in ${unready.playlist.name} $verb ready. Opens ${unready.playlist.name}"
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .border(1.5.dp, HitoColors.Warning, CircleShape)
        )
        Text(
            text = "${unready.unready} $countWord in ${unready.playlist.name} $verb ready",
            style = HitoTypography.small,
            color = HitoColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "Find sources",
            style = HitoTypography.smallBold,
            color = HitoColors.Focus
        )
    }
}

@Composable
private fun HomeEmpty(
    admin: Boolean,
    onChooseFolder: () -> Unit,
    onImportPlaylist: () -> Unit,
    onConnectService: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(HitoColors.Field)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Your library is still empty",
            style = HitoTypography.pageTitle,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = if (admin) {
                "Start with one of these. You can do all three."
            } else {
                "Ask your administrator to give you access to a music library, or start with a playlist or a service."
            },
            style = HitoTypography.small,
            color = HitoColors.Soft
        )
        if (admin) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Accent)
                    .clickable(role = Role.Button, onClick = onChooseFolder)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Choose a music folder",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.OnAccent
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(CircleShape)
                .border(1.dp, HitoColors.Accent, CircleShape)
                .clickable(role = Role.Button, onClick = onImportPlaylist)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Import a playlist",
                style = HitoTypography.bodyMedium,
                color = HitoColors.Text
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(CircleShape)
                .border(1.dp, HitoColors.Line, CircleShape)
                .clickable(role = Role.Button, onClick = onConnectService)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Connect a service",
                style = HitoTypography.bodyMedium,
                color = HitoColors.Text
            )
        }
    }
}

@Composable
private fun RecentlyAddedSection(
    feed: FeedState<Album>,
    onOpenAlbum: (Album) -> Unit,
    onMenuAlbum: (Album) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Recently added",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        when {
            feed.isEmpty -> {
                Text(
                    text = "Albums you add show up here. An administrator adds music folders in Settings.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }
            feed.failed && feed.items.isEmpty() -> {
                FeedFooter(feed = feed)
            }
            feed.items.isEmpty() -> {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.semantics { contentDescription = "Loading recently added albums" }
                ) {
                    items(3) {
                        Box(
                            modifier = Modifier
                                .size(136.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(HitoColors.Field)
                        )
                    }
                }
            }
            else -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(feed.items.take(20), key = { it.id }) { album ->
                        AlbumCard(
                            album = album,
                            width = 136.dp,
                            onClick = { onOpenAlbum(album) },
                            onLongClick = { onMenuAlbum(album) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentlyPlayedSection(
    albums: List<Album>,
    onOpenAlbum: (Album) -> Unit,
    onMenuAlbum: (Album) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Recently played",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        if (albums.isEmpty()) {
            Text(
                text = "Play something and it will show up here.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(albums, key = { it.id }) { album ->
                    AlbumCard(
                        album = album,
                        width = 136.dp,
                        onClick = { onOpenAlbum(album) },
                        onLongClick = { onMenuAlbum(album) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YourArtistsSection(
    artists: List<Artist>,
    onOpenArtist: (Artist) -> Unit,
    onMenuArtist: (Artist) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Your artists",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(artists, key = { it.id }) { artist ->
                Column(
                    modifier = Modifier
                        .width(136.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(
                            onClick = { onOpenArtist(artist) },
                            onLongClick = { onMenuArtist(artist) }
                        )
                        .semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(136.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Tile)
                            .clearAndSetSemantics {},
                        contentAlignment = Alignment.Center
                    ) {
                        HitoIcon(
                            name = "person",
                            size = 44.dp,
                            tint = HitoColors.CoverMark
                        )
                    }
                    Column {
                        Text(
                            text = artist.name,
                            style = HitoTypography.small,
                            color = HitoColors.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = artist.countLabel,
                            style = HitoTypography.small,
                            color = HitoColors.Quiet,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
