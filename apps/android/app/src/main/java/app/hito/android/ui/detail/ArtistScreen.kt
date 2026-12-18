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
import app.hito.android.core.HitoRoute
import app.hito.android.core.LibraryRow
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.core.TrackList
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
import app.hito.kit.catalog.ArtistGroups
import app.hito.kit.catalog.ArtistPage
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArtistScreen(
    artist: Artist,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var detail by remember(artist.id) { mutableStateOf<ArtistPage.Detail?>(null) }
    var problem by remember(artist.id) { mutableStateOf<String?>(null) }
    var identities by remember(artist.id) { mutableStateOf<List<ArtistGroup>>(emptyList()) }
    var refreshing by remember(artist.id) { mutableStateOf(false) }
    var menuTrack by remember(artist.id) { mutableStateOf<Track?>(null) }
    var menuAlbum by remember(artist.id) { mutableStateOf<Album?>(null) }
    var artistChoice by remember(artist.id) { mutableStateOf<Pair<String, String?>?>(null) }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            val loaded = ArtistPage(api = currentApi).load(artist.id)
            detail = loaded
            problem = null
            identities = try {
                ArtistGroups(api = currentApi).named(artist.name)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "This artist couldn't load. Pull to try again."
        }
    }

    LaunchedEffect(artist.id, api) {
        load()
    }

    val loadedDetail = detail
    val albumRows = remember(loadedDetail?.albums) {
        (loadedDetail?.albums ?: emptyList()).chunked(2)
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
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Tile),
                        contentAlignment = Alignment.Center
                    ) {
                        HitoIcon(
                            name = "person",
                            size = 40.dp,
                            tint = HitoColors.CoverMark
                        )
                    }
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
                            text = loadedDetail?.name ?: artist.name,
                            style = HitoTypography.title,
                            color = HitoColors.Text,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = loadedDetail?.stats ?: ArtistPage.counts(
                                tracks = artist.trackCount,
                                albums = artist.albumCount,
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
                                    player?.play(tracks, at = 0, from = artist.name)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(role = Role.Button) {
                                            player?.play(tracks.shuffled(), at = 0, from = artist.name)
                                        }
                                        .semantics { contentDescription = "Shuffle ${artist.name}" },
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
                    itemsIndexed(loadedDetail.tracks, key = { _, t -> "track-${t.id}" }) { index, track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        player?.play(loadedDetail.tracks, at = index, from = loadedDetail.name)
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
                    if (loadedDetail.tracksTotal > loadedDetail.tracks.size) {
                        item {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clickable(role = Role.Button) {
                                        navigator.navigate(HitoRoute.TrackListRoute(TrackList.ArtistTracks(artist)))
                                    },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "All ${loadedDetail.tracksTotal} tracks",
                                    style = HitoTypography.smallStrong.tnum(),
                                    color = HitoColors.Focus
                                )
                            }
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
                    itemsIndexed(albumRows, key = { idx, _ -> "alb-row-$idx" }) { _, pair ->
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

                if (identities.isNotEmpty()) {
                    itemsIndexed(identities, key = { _, id -> "identity-${id.id}" }) { _, identity ->
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable(role = Role.Button) {
                                    navigator.navigate(HitoRoute.ArtistGroupDetail(identity))
                                }
                                .semantics {
                                    contentDescription = "Discography of ${identity.name}"
                                },
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Discography",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.Focus
                            )
                            HitoIcon(
                                name = "chevron-right",
                                size = 14.dp,
                                tint = HitoColors.Focus
                            )
                        }
                    }
                }

                if (loadedDetail.appearances.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Appears on",
                                style = HitoTypography.section,
                                color = HitoColors.Text,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "Recordings that credit this artist as a guest",
                                style = HitoTypography.small,
                                color = HitoColors.Quiet
                            )
                        }
                    }
                    itemsIndexed(loadedDetail.appearances, key = { _, t -> "app-${t.id}" }) { index, track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        player?.play(
                                            loadedDetail.appearances,
                                            at = index,
                                            from = "${loadedDetail.name} appearances"
                                        )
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
