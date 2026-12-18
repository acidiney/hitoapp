package app.hito.android.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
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
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.api.HitoAPI
import app.hito.kit.library.Album
import app.hito.kit.library.Genre
import app.hito.kit.library.GenreDetail
import app.hito.kit.library.Genres
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val GENRE_PREVIEW_COUNT = 12

private val GenreTones: List<Color> = listOf(
    Color(0xFF7A3B1D),
    Color(0xFF1F4A43),
    Color(0xFF2B2F6B),
    Color(0xFF5A2A4F),
    Color(0xFF4A4A1F),
    Color(0xFF25405F)
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GenreTilesSection(
    genres: List<Genre>,
    onOpenGenre: (Genre) -> Unit,
    onMenuGenre: (Genre) -> Unit,
    modifier: Modifier = Modifier
) {
    if (genres.isEmpty()) return
    var showAll by remember { mutableStateOf(false) }
    val shown = if (showAll) genres else genres.take(GENRE_PREVIEW_COUNT)
    val isAccessibilityScale = LocalDensity.current.fontScale >= 1.5f
    val columns = if (isAccessibilityScale) 1 else 2

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Genres you own",
                style = HitoTypography.section,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            if (genres.size > GENRE_PREVIEW_COUNT) {
                TextAction(
                    title = if (showAll) "Show fewer" else "Show all ${genres.size}"
                ) {
                    showAll = !showAll
                }
            }
        }
        val rows = shown.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEachIndexed { rowIndex, rowGenres ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowGenres.forEachIndexed { colIndex, genre ->
                        val flatIndex = rowIndex * columns + colIndex
                        val tone = GenreTones[flatIndex % GenreTones.size]
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 104.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(tone)
                                .combinedClickable(
                                    onClick = { onOpenGenre(genre) },
                                    onLongClick = { onMenuGenre(genre) }
                                )
                                .padding(14.dp)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "${genre.title}, ${genre.count}"
                                },
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Spacer(modifier = Modifier.height(18.dp))
                            Text(
                                text = genre.title,
                                style = HitoTypography.genreName,
                                color = HitoColors.Text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = genre.count,
                                style = HitoTypography.caption.tnum(),
                                color = HitoColors.Text
                            )
                        }
                    }
                    if (rowGenres.size < columns) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GenreScreen(
    genre: Genre,
    modifier: Modifier = Modifier,
    onChooseArtist: ((recordingId: String, credit: String?) -> Unit)? = null
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    var detail by remember(genre.key) { mutableStateOf<GenreDetail?>(null) }
    var failed by remember(genre.key) { mutableStateOf(false) }
    var refreshing by remember(genre.key) { mutableStateOf(false) }
    var paged by remember(genre.key) { mutableStateOf<List<Track>?>(null) }
    var cursor by remember(genre.key) { mutableStateOf<String?>(null) }
    var loadingMore by remember(genre.key) { mutableStateOf(false) }
    var moreFailed by remember(genre.key) { mutableStateOf(false) }
    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var menuAlbum by remember { mutableStateOf<Album?>(null) }

    suspend fun loadDetail() {
        val currentApi = api ?: return
        failed = false
        try {
            detail = Genres(currentApi).detail(genre.key)
            paged = null
            cursor = null
            moreFailed = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
        }
    }

    suspend fun loadMore() {
        val currentApi = api ?: return
        val currentDetail = detail ?: return
        if (loadingMore) return
        loadingMore = true
        moreFailed = false
        try {
            val past = if (paged == null) currentDetail.tracks.size else 0
            val page = Genres(currentApi).tracks(
                key = genre.key,
                after = if (paged == null) null else cursor,
                past = past
            )
            val existing = paged ?: emptyList()
            val known = existing.map { it.id }.toSet()
            paged = existing + page.items.filter { it.id !in known }
            cursor = page.next
        } catch (error: CancellationException) {
            throw error
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 422) {
                paged = null
                cursor = null
                moreFailed = true
            } else {
                moreFailed = true
                model.handle(error)
            }
        } catch (error: Exception) {
            moreFailed = true
            model.handle(error)
        } finally {
            loadingMore = false
        }
    }

    LaunchedEffect(genre.key, api) {
        if (detail == null && api != null) {
            loadDetail()
        }
    }

    val loadedDetail = detail
    val shownTracks = if (loadedDetail != null) (paged ?: loadedDetail.tracks) else emptyList()
    val hasMoreTracks = if (loadedDetail == null) false else if (paged == null) loadedDetail.mayHaveMore else cursor != null

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                try {
                    loadDetail()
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GenreCover(albums = loadedDetail?.albums ?: emptyList(), size = 96.dp)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Genre",
                            style = HitoTypography.label,
                            color = HitoColors.Soft
                        )
                        Text(
                            text = genre.title,
                            style = HitoTypography.display,
                            color = HitoColors.Text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = "${(loadedDetail?.genre ?: genre).count} in your library",
                            style = HitoTypography.small.tnum(),
                            color = HitoColors.Soft
                        )
                    }
                }
            }

            if (failed) {
                item(key = "failed") {
                    Row(
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "This genre didn't load.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        TextAction(title = "Try again") {
                            scope.launch { loadDetail() }
                        }
                    }
                }
            } else if (loadedDetail == null) {
                item(key = "loading") {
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
            } else {
                if (shownTracks.isNotEmpty()) {
                    item(key = "actions") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayAllButton(label = "Play") {
                                player?.play(shownTracks, at = 0, from = genre.title)
                            }
                            OutlineButton(title = "Shuffle") {
                                player?.play(shownTracks.shuffled(), at = 0, from = genre.title)
                            }
                        }
                    }
                }

                if (loadedDetail.albums.isNotEmpty()) {
                    item(key = "albums_heading") {
                        Text(
                            text = "Albums",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .semantics { heading() }
                        )
                    }
                    item(key = "albums_row") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(end = 16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(loadedDetail.albums, key = { it.id }) { album ->
                                AlbumCard(
                                    album = album,
                                    width = 136.dp,
                                    onClick = { navigator.navigate(HitoRoute.AlbumDetail(album)) },
                                    onLongClick = { menuAlbum = album }
                                )
                            }
                        }
                    }
                }

                item(key = "tracks_heading") {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Tracks",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                        if (loadedDetail.genre.trackCount > shownTracks.size) {
                            Text(
                                text = "Showing ${shownTracks.size} of ${loadedDetail.genre.shortCount} tracks.",
                                style = HitoTypography.small.tnum(),
                                color = HitoColors.Soft
                            )
                        }
                    }
                }

                itemsIndexed(shownTracks, key = { _, track -> track.id }) { index, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { player?.play(shownTracks, at = index, from = genre.title) },
                                onLongClick = { menuTrack = track }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LibraryRow(
                            track = track,
                            isCurrent = currentTrack?.id == track.id,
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

                if (hasMoreTracks) {
                    item(key = "load_more") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (moreFailed) {
                                Text(
                                    text = "More tracks didn't load.",
                                    style = HitoTypography.small,
                                    color = HitoColors.Soft
                                )
                            }
                            TextAction(
                                title = when {
                                    loadingMore -> "Loading…"
                                    moreFailed -> "Try again"
                                    else -> "Load more tracks"
                                }
                            ) {
                                if (!loadingMore) {
                                    scope.launch { loadMore() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )
    AlbumItemMenuSheet(
        album = menuAlbum,
        onDismiss = { menuAlbum = null },
        onChooseArtist = onChooseArtist
    )
}

@Composable
fun GenreCover(
    albums: List<Album>,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    if (albums.size >= 4) {
        val half = size / 2
        Column(
            modifier = modifier
                .size(size)
                .clip(shape)
                .clearAndSetSemantics {}
        ) {
            Row {
                Cover(path = albums[0].artworkPath, size = half, radius = 0.dp)
                Cover(path = albums[1].artworkPath, size = half, radius = 0.dp)
            }
            Row {
                Cover(path = albums[2].artworkPath, size = half, radius = 0.dp)
                Cover(path = albums[3].artworkPath, size = half, radius = 0.dp)
            }
        }
    } else if (albums.isNotEmpty()) {
        Cover(
            path = albums.first().artworkPath,
            size = size,
            radius = 10.dp,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(HitoColors.Tile)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(
                name = "note",
                size = 40.dp,
                tint = HitoColors.CoverMark
            )
        }
    }
}
