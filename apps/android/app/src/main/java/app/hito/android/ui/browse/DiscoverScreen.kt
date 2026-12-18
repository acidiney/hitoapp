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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import app.hito.android.core.HitoRoute
import app.hito.android.core.LibraryRow
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.Playlists
import app.hito.kit.library.ArtistRadio
import app.hito.kit.library.Discovery
import app.hito.kit.library.FeaturedItem
import app.hito.kit.library.FeaturedShelf
import app.hito.kit.library.Genre
import app.hito.kit.library.Genres
import app.hito.kit.library.RadioArtist
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DiscoverScreen(
    openSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    var genres by remember { mutableStateOf<List<Genre>>(emptyList()) }
    var artists by remember { mutableStateOf<List<RadioArtist>?>(null) }
    var heroLabel by remember { mutableStateOf("") }
    var hero by remember { mutableStateOf<ArtistRadio?>(null) }
    var shelf by remember { mutableStateOf<FeaturedShelf?>(null) }
    var starting by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var menuCollection by remember { mutableStateOf<CollectionMenuRequest?>(null) }
    var menuRadioArtist by remember { mutableStateOf<RadioArtist?>(null) }
    var menuFeaturedItem by remember { mutableStateOf<FeaturedItem?>(null) }

    suspend fun load() {
        val currentApi = api ?: return
        val discovery = Discovery(currentApi)
        problem = null
        try {
            val found = discovery.artists()
            artists = found.items
            heroLabel = found.heroLabel
            val first = found.items.firstOrNull()
            if (first != null) {
                hero = try {
                    discovery.radio(first.id)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            artists = emptyList()
            problem = "Discover didn't load. Pull to try again."
            model.handle(error)
        }
        shelf = try {
            discovery.featured()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        genres = try {
            Genres(currentApi).list()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            genres
        }
    }

    suspend fun startRadio(artist: RadioArtist) {
        val currentApi = api ?: return
        if (starting != null) return
        starting = artist.id
        problem = null
        notice = null
        try {
            val radio = if (artist.id == artists?.firstOrNull()?.id && hero != null) {
                hero!!
            } else {
                Discovery(currentApi).radio(artist.id)
            }
            if (radio.tracks.isEmpty()) {
                problem = ArtistRadio.nothingPlayable(artist.name)
                return
            }
            player?.play(radio.tracks, at = 0, from = "${artist.name} radio")
            notice = radio.playing
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "${artist.name} radio didn't start. Try again."
            model.handle(error)
        } finally {
            starting = null
        }
    }

    suspend fun openFeatured(item: FeaturedItem) {
        val currentApi = api ?: return
        problem = null
        try {
            val id = Discovery(currentApi).open(item)
            navigator.navigate(
                HitoRoute.PlaylistDetail(
                    Playlist(id = id, name = item.title, kind = Playlist.Kind.FOLLOWED)
                )
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "${item.title} didn't open. Try again."
            model.handle(error)
        }
    }

    suspend fun playFeatured(item: FeaturedItem) {
        val currentApi = api ?: return
        if (starting != null) return
        starting = item.id
        problem = null
        try {
            val id = Discovery(currentApi).open(item)
            val detail = Playlists(currentApi).detail(id)
            if (detail.tracks.isEmpty()) {
                navigator.navigate(HitoRoute.PlaylistDetail(detail.playlist))
                problem = "${item.title} has nothing to play yet."
                return
            }
            player?.play(detail.tracks, at = 0, from = item.title)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "${item.title} didn't play. Try again."
            model.handle(error)
        } finally {
            starting = null
        }
    }

    LaunchedEffect(api) {
        if (artists == null && api != null) {
            load()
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
            .clipToBounds()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item(key = "title") {
                Text(
                    text = "Discover",
                    style = HitoTypography.title,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
            }

            val currentProblem = problem
            if (currentProblem != null) {
                item(key = "problem") {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = HitoColors.Warning,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            val loadedArtists = artists
            if (loadedArtists == null) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = HitoColors.Soft,
                            strokeWidth = 2.5.dp
                        )
                    }
                }
            } else {
                val first = loadedArtists.firstOrNull()
                if (first != null) {
                    item(key = "hero") {
                        HeroRadioCard(
                            artist = first,
                            heroLabel = heroLabel,
                            hero = hero,
                            starting = starting == first.id,
                            busy = starting != null,
                            currentTrackId = currentTrack?.id,
                            onStart = { scope.launch { startRadio(first) } },
                            onPlayTrack = { tracks, index ->
                                player?.play(tracks, at = index, from = "${first.name} radio")
                            },
                            onMenuTrack = { menuTrack = it }
                        )
                    }
                    val currentNotice = notice
                    if (currentNotice != null) {
                        item(key = "notice") {
                            Text(
                                text = currentNotice,
                                style = HitoTypography.small,
                                color = HitoColors.Soft,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                }

                if (genres.isNotEmpty()) {
                    item(key = "genres") {
                        GenreTilesSection(
                            genres = genres,
                            onOpenGenre = { navigator.navigate(HitoRoute.GenreDetail(it)) },
                            onMenuGenre = { menuCollection = genreCollectionMenuRequest(it) }
                        )
                    }
                }

                if (loadedArtists.isNotEmpty()) {
                    item(key = "artists_heading") {
                        Text(
                            text = "Start a radio from an artist",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    items(loadedArtists, key = { it.id }) { artist ->
                        val isStarting = starting == artist.id
                        val trackCountText = "${artist.tracks} ${if (artist.tracks == 1) "track" else "tracks"} in your library"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .clip(CircleShape)
                                .background(HitoColors.Field)
                                .combinedClickable(
                                    enabled = starting == null,
                                    onClick = { scope.launch { startRadio(artist) } },
                                    onLongClick = { menuRadioArtist = artist }
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "Start ${artist.name} radio"
                                },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioArtistAvatar(artist = artist, size = 44.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = artist.name,
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isStarting) "Building your radio…" else trackCountText,
                                    style = HitoTypography.small.tnum(),
                                    color = HitoColors.Quiet,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isStarting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = HitoColors.Soft,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                HitoIcon(
                                    name = "play",
                                    size = 14.dp,
                                    tint = HitoColors.Accent,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                        }
                    }
                } else {
                    item(key = "no_radios") {
                        Text(
                            text = "No artist radios yet. Radios start from artists Hito has matched on MusicBrainz, and none in your library are matched yet.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }
            }

            item(key = "outside_header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Outside your library",
                        style = HitoTypography.section,
                        color = HitoColors.Text,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Search a plugin directly. What you find stays outside your library until you add it.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(CircleShape)
                            .border(1.dp, HitoColors.Line, CircleShape)
                            .clickable(role = Role.Button, onClick = openSearch)
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HitoIcon(name = "search", size = 18.dp, tint = HitoColors.Quiet)
                        Text(
                            text = "Search a plugin",
                            style = HitoTypography.body,
                            color = HitoColors.Quiet
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            val featuredShelf = shelf
            if (featuredShelf is FeaturedShelf.Available && featuredShelf.items.isNotEmpty()) {
                item(key = "featured_label") {
                    Text(
                        text = "Featured · chosen by the plugin, not by Hito",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Soft
                    )
                }
                items(featuredShelf.items, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(HitoColors.Field)
                            .combinedClickable(
                                onClick = { scope.launch { openFeatured(item) } },
                                onLongClick = { menuFeaturedItem = item }
                            )
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(HitoColors.Tile)
                                .clearAndSetSemantics {},
                            contentAlignment = Alignment.Center
                        ) {
                            HitoIcon(name = "playlist", size = 20.dp, tint = HitoColors.Quiet)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = HitoTypography.bodyMedium,
                                color = HitoColors.Text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.detail,
                                style = HitoTypography.small,
                                color = HitoColors.Quiet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        RoundActionButton(
                            icon = "play",
                            label = "Play ${item.title}",
                            busy = starting == item.id,
                            onClick = { scope.launch { playFeatured(item) } }
                        )
                        RoundActionButton(
                            icon = "plus",
                            label = "Open ${item.title}",
                            onClick = { scope.launch { openFeatured(item) } }
                        )
                    }
                }
            }
        }
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )
    CollectionItemMenuSheet(
        request = menuCollection,
        onDismiss = { menuCollection = null }
    )
    RadioItemMenuSheet(
        artist = menuRadioArtist,
        onDismiss = { menuRadioArtist = null },
        busy = starting != null,
        onStartRadio = { artist -> scope.launch { startRadio(artist) } }
    )
    FeaturedItemMenuSheet(
        item = menuFeaturedItem,
        onDismiss = { menuFeaturedItem = null },
        onPlay = { item -> scope.launch { playFeatured(item) } },
        onOpen = { item -> scope.launch { openFeatured(item) } }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroRadioCard(
    artist: RadioArtist,
    heroLabel: String,
    hero: ArtistRadio?,
    starting: Boolean,
    busy: Boolean,
    currentTrackId: String?,
    onStart: () -> Unit,
    onPlayTrack: (List<Track>, Int) -> Unit,
    onMenuTrack: (Track) -> Unit
) {
    val reachText = hero?.reach
        ?: "${artist.tracks} ${if (artist.tracks == 1) "track" else "tracks"} in your library"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(HitoColors.Field)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioArtistAvatar(artist = artist, size = 72.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = heroLabel,
                    style = HitoTypography.smallStrong,
                    color = HitoColors.Soft
                )
                Text(
                    text = "${artist.name} radio",
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = reachText,
            style = HitoTypography.small,
            color = HitoColors.Soft
        )
        if (hero != null && hero.tracks.isNotEmpty()) {
            val previewTracks = hero.tracks.take(3)
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text(
                    text = "First up",
                    style = HitoTypography.smallStrong,
                    color = HitoColors.Quiet
                )
                previewTracks.forEachIndexed { index, track ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { onPlayTrack(previewTracks, index) },
                                onLongClick = { onMenuTrack(track) }
                            )
                    ) {
                        LibraryRow(
                            track = track,
                            isCurrent = currentTrackId == track.id
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .clip(CircleShape)
                .background(HitoColors.Accent)
                .clickable(
                    enabled = !busy,
                    role = Role.Button,
                    onClick = onStart
                )
                .padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (starting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = HitoColors.OnAccent,
                    strokeWidth = 2.dp
                )
            } else {
                HitoIcon(name = "play", size = 16.dp, tint = HitoColors.OnAccent)
            }
            Text(
                text = if (starting) "Building your radio…" else "Start radio",
                style = HitoTypography.bodyStrong,
                color = HitoColors.OnAccent
            )
        }
    }
}

@Composable
private fun RadioArtistAvatar(
    artist: RadioArtist,
    size: Dp
) {
    val path = artist.artworkPath
    if (path != null) {
        Cover(path = path, size = size, mark = "person", round = true)
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(HitoColors.Tile)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(
                name = "person",
                size = size * 0.42f,
                tint = HitoColors.Quiet
            )
        }
    }
}
