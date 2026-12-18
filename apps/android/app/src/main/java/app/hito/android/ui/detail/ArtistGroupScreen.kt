package app.hito.android.ui.detail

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.CatalogRelease
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LibraryRow
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.browse.AlbumCard
import app.hito.android.ui.browse.AlbumItemMenuSheet
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.browse.TrackItemMenuSheet
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.catalog.ArtistGroupDetail
import app.hito.kit.catalog.ArtistGroups
import app.hito.kit.catalog.ArtistPage
import app.hito.kit.catalog.DiscographyRead
import app.hito.kit.catalog.ReleaseGroup
import app.hito.kit.library.Album
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArtistGroupScreen(
    group: ArtistGroup,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var detail by remember(group.id) { mutableStateOf<ArtistGroupDetail?>(null) }
    var problem by remember(group.id) { mutableStateOf<String?>(null) }
    var releases by remember(group.id) { mutableStateOf<List<ReleaseGroup>>(emptyList()) }
    var owned by remember(group.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var continuation by remember(group.id) { mutableStateOf<String?>(null) }
    var discographyNote by remember(group.id) { mutableStateOf<String?>(null) }
    var loadingReleases by remember(group.id) { mutableStateOf(false) }
    var refreshing by remember(group.id) { mutableStateOf(false) }
    var menuTrack by remember(group.id) { mutableStateOf<Track?>(null) }
    var menuAlbum by remember(group.id) { mutableStateOf<Album?>(null) }
    var artistChoice by remember(group.id) { mutableStateOf<Pair<String, String?>?>(null) }

    suspend fun read(cursor: String?) {
        val currentApi = api ?: return
        val groups = ArtistGroups(api = currentApi)
        loadingReleases = true
        try {
            when (val result = groups.discography(group, continuation = cursor)) {
                is DiscographyRead.Available -> {
                    releases = releases + result.items
                    continuation = result.continuation
                    val found = try {
                        groups.library(group, releaseGroups = result.items.map { it.id })
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        emptyMap()
                    }
                    if (found.isNotEmpty()) {
                        owned = buildMap {
                            putAll(owned)
                            for ((k, v) in found) {
                                putIfAbsent(k, v)
                            }
                        }
                    }
                }
                is DiscographyRead.Unavailable -> {
                    discographyNote = result.reason
                    continuation = null
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            discographyNote = "Couldn't load the discography. Your own albums are still listed."
        } finally {
            loadingReleases = false
        }
    }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            detail = ArtistGroups(api = currentApi).detail(group.id)
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "This artist couldn't load. Pull to try again."
            return
        }
        releases = emptyList()
        owned = emptyMap()
        continuation = null
        discographyNote = null
        read(cursor = null)
    }

    LaunchedEffect(group.id, api) {
        if (detail == null) {
            load()
        }
    }

    fun libraryAlbum(id: String, release: ReleaseGroup, currentDetail: ArtistGroupDetail): Album =
        currentDetail.albums.firstOrNull { it.id == id } ?: Album(
            id = id,
            title = release.title,
            artist = group.name,
            trackCount = 0,
            year = release.year?.toIntOrNull(),
            durationMs = null
        )

    val loadedDetail = detail
    val albumRows = remember(loadedDetail?.albums) {
        (loadedDetail?.albums ?: emptyList()).chunked(2)
    }
    val sections = remember(releases) {
        ReleaseGroup.sections(releases)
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cover(
                        path = group.artworkPath,
                        size = 104.dp,
                        radius = 52.dp,
                        mark = "person",
                        round = true
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Artist",
                            style = HitoTypography.label,
                            color = HitoColors.Quiet
                        )
                        Text(
                            text = group.name,
                            style = HitoTypography.title,
                            color = HitoColors.Text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = loadedDetail?.stats ?: ArtistPage.counts(
                                tracks = group.recordingCount,
                                albums = group.releaseCount,
                                featured = 0
                            ),
                            style = HitoTypography.small.tnum(),
                            color = HitoColors.Soft
                        )
                        val tracks = loadedDetail?.tracks ?: emptyList()
                        if (tracks.isNotEmpty()) {
                            Row(
                                modifier = Modifier.padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlayAllButton(label = "Play") {
                                    player?.play(tracks, at = 0, from = group.name)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(role = Role.Button) {
                                            player?.play(tracks.shuffled(), at = 0, from = group.name)
                                        }
                                        .semantics { contentDescription = "Shuffle ${group.name}" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(
                                        name = "shuffle",
                                        size = 20.dp,
                                        tint = HitoColors.Text
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (loadedDetail != null) {
                if (loadedDetail.tracks.isNotEmpty()) {
                    item {
                        Text(
                            text = "Tracks",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    val shownTracks = loadedDetail.tracks.take(5)
                    itemsIndexed(shownTracks, key = { _, t -> "gtrack-${t.id}" }) { index, track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        player?.play(loadedDetail.tracks, at = index, from = group.name)
                                    },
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
                }

                if (albumRows.isNotEmpty()) {
                    item {
                        Text(
                            text = "Albums in your library",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    itemsIndexed(albumRows, key = { idx, _ -> "galb-row-$idx" }) { _, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { album ->
                                AlbumCard(
                                    album = album,
                                    modifier = Modifier.weight(1f),
                                    onClick = { navigator.navigate(HitoRoute.AlbumDetail(album)) },
                                    onLongClick = { menuAlbum = album }
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Discography",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                        val note = discographyNote
                        if (note != null) {
                            Text(
                                text = note,
                                style = HitoTypography.small,
                                color = HitoColors.Quiet
                            )
                        } else if (releases.isEmpty() && loadingReleases) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = HitoColors.Soft,
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Loading discography…",
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                            }
                        } else if (releases.isEmpty()) {
                            Text(
                                text = "No releases listed for this artist. Your own albums are still listed.",
                                style = HitoTypography.small,
                                color = HitoColors.Quiet
                            )
                        }
                    }
                }

                sections.forEach { section ->
                    item(key = "sec-${section.title}") {
                        Text(
                            text = section.title,
                            style = HitoTypography.smallStrong,
                            color = HitoColors.Soft,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    items(section.items, key = { "rel-${section.title}-${it.id}" }) { release ->
                        val releaseId = owned[release.id]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clickable(role = Role.Button) {
                                    if (releaseId != null) {
                                        navigator.navigate(
                                            HitoRoute.AlbumDetail(libraryAlbum(releaseId, release, loadedDetail))
                                        )
                                    } else {
                                        navigator.navigate(
                                            HitoRoute.CatalogAlbum(CatalogRelease(group = group, release = release))
                                        )
                                    }
                                },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = release.title,
                                    style = HitoTypography.body,
                                    color = HitoColors.Text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val year = release.year
                                if (year != null) {
                                    Text(
                                        text = year,
                                        style = HitoTypography.small.tnum(),
                                        color = HitoColors.Quiet
                                    )
                                }
                            }
                            if (releaseId != null) {
                                Text(
                                    text = "In your library",
                                    style = HitoTypography.small,
                                    color = HitoColors.Focus
                                )
                            }
                        }
                    }
                }

                if (continuation != null) {
                    item {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable(enabled = !loadingReleases, role = Role.Button) {
                                    scope.launch { read(cursor = continuation) }
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = if (loadingReleases) "Loading more releases…" else "Load more releases",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.Focus
                            )
                        }
                    }
                }
            } else if (problem != null) {
                item {
                    Text(
                        text = problem ?: "",
                        style = HitoTypography.small,
                        color = HitoColors.Warning
                    )
                }
            } else {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 80.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = HitoColors.Soft)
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
        onChooseArtist = { recordingId, credit ->
            artistChoice = recordingId to credit
        }
    )

    val choice = artistChoice
    if (choice != null) {
        ArtistSheet(
            recordingId = choice.first,
            credit = choice.second,
            onDismiss = { artistChoice = null },
            onChosen = {}
        )
    }
}
