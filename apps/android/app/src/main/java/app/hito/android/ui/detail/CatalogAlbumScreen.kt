package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.CatalogRelease
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.browse.TrackItemMenuSheet
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.catalog.AlbumEditions
import app.hito.kit.catalog.CatalogAnchor
import app.hito.kit.catalog.CompleteAlbum
import app.hito.kit.catalog.EditionOption
import app.hito.kit.catalog.EditionRead
import app.hito.kit.catalog.EditionTrack
import app.hito.kit.catalog.ReleaseGroup
import app.hito.kit.catalog.TrackAudio
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun CatalogAlbumScreen(
    route: CatalogRelease,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    var options by remember(route) { mutableStateOf<List<EditionOption>?>(null) }
    var chosen by remember(route) { mutableStateOf<EditionOption?>(null) }
    var edition by remember(route) { mutableStateOf<EditionRead?>(null) }
    var problem by remember(route) { mutableStateOf<String?>(null) }
    var adding by remember(route) { mutableStateOf<Set<String>>(emptySet()) }
    var notes by remember(route) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var editionMenuExpanded by remember(route) { mutableStateOf(false) }
    var menuTrack by remember(route) { mutableStateOf<Track?>(null) }

    val anchor = remember(route) {
        CatalogAnchor(recordingId = route.group.recordingId, associationId = route.group.associationId)
    }
    val complete: CompleteAlbum? = (edition as? EditionRead.Available)?.album
    val playable: List<Track> = remember(complete) {
        complete?.tracks?.mapNotNull { it.owned } ?: emptyList()
    }
    val kind = when (route.release.kind) {
        ReleaseGroup.Kind.ALBUM -> "Album"
        ReleaseGroup.Kind.EP -> "EP"
        ReleaseGroup.Kind.SINGLE -> "Single"
        null -> "Release"
    }

    suspend fun read(option: EditionOption) {
        val currentApi = api ?: return
        chosen = option
        edition = null
        notes = emptyMap()
        try {
            edition = AlbumEditions(api = currentApi).catalog(option, anchor = anchor)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "This edition couldn't load."
            model.handle(error)
        }
    }

    suspend fun load() {
        val currentApi = api ?: return
        problem = null
        try {
            val found = AlbumEditions(api = currentApi).editions(of = route.release.id, anchor = anchor)
            options = found
            val first = found.firstOrNull()
            if (first != null) {
                read(first)
            } else {
                edition = EditionRead.Unavailable("No editions found for this release.")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (refused: EditionOption.Unavailable) {
            options = emptyList()
            edition = EditionRead.Unavailable(refused.reason)
        } catch (error: Exception) {
            problem = "This album couldn't load."
            model.handle(error)
        }
    }

    fun find(track: EditionTrack, inAlbum: CompleteAlbum) {
        val currentApi = api ?: return
        scope.launch {
            adding = adding + track.id
            try {
                when (val result = AlbumEditions(api = currentApi).find(track, of = inAlbum, anchor = anchor)) {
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
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                notes = notes + (track.id to PluginTrouble.message(error, "Couldn't find audio"))
                model.handle(error)
            } finally {
                adding = adding - track.id
            }
        }
    }

    LaunchedEffect(route, api) {
        if (options == null) {
            load()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = kind,
                        style = HitoTypography.label,
                        color = HitoColors.Quiet
                    )
                    Text(
                        text = route.release.title,
                        style = HitoTypography.title,
                        color = HitoColors.Text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = listOfNotNull(route.group.name, route.release.year, complete?.summary).joinToString(" · "),
                        style = HitoTypography.small.tnum(),
                        color = HitoColors.Soft
                    )
                }
                val currentOptions = options
                if (playable.isNotEmpty() || (currentOptions != null && currentOptions.size > 1)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (playable.isNotEmpty()) {
                            PlayAllButton(label = "Play") {
                                player?.play(playable, at = 0, from = route.release.title)
                            }
                        }
                        if (currentOptions != null && currentOptions.size > 1) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(role = Role.Button) { editionMenuExpanded = true }
                                        .padding(horizontal = 16.dp)
                                        .semantics {
                                            contentDescription = "Edition, ${chosen?.name ?: "not chosen"}"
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
                                        text = chosen?.name ?: "Choose",
                                        style = HitoTypography.bodyMedium,
                                        color = HitoColors.Text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    HitoIcon(
                                        name = "chevron-down",
                                        size = 14.dp,
                                        tint = HitoColors.Text
                                    )
                                }
                                DropdownMenu(
                                    expanded = editionMenuExpanded,
                                    onDismissRequest = { editionMenuExpanded = false },
                                    containerColor = HitoColors.Menu
                                ) {
                                    currentOptions.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.label, color = HitoColors.Text) },
                                            trailingIcon = if (option.id == chosen?.id) {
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
                                                scope.launch { read(option) }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val currentProblem = problem
        val currentEdition = edition
        if (currentProblem != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = HitoColors.Warning,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    TextAction(title = "Try again") {
                        scope.launch { load() }
                    }
                }
            }
        } else if (currentEdition is EditionRead.Unavailable) {
            item {
                Text(
                    text = currentEdition.reason,
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
        } else if (complete != null) {
            items(complete.tracks, key = { it.id }) { editionTrack ->
                val owned = editionTrack.owned
                if (owned != null) {
                    AlbumOwnedTrackRow(
                        track = owned,
                        isCurrent = currentTrack?.id == owned.id,
                        onPlay = {
                            val index = playable.indexOfFirst { it.id == owned.id }.coerceAtLeast(0)
                            player?.play(playable, at = index, from = route.release.title)
                        },
                        onMore = { menuTrack = owned }
                    )
                } else {
                    val finding = editionTrack.id in adding
                    val canFind = complete.addable.any { it.id == editionTrack.id } && notes[editionTrack.id] == null
                    AlbumMissingTrackRow(
                        title = editionTrack.title,
                        note = notes[editionTrack.id] ?: editionTrack.note ?: "",
                        finding = finding,
                        canAdd = canFind,
                        addEnabled = adding.isEmpty(),
                        onAdd = { find(editionTrack, complete) }
                    )
                }
            }
        } else {
            item {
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
                        text = "Loading album…",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
            }
        }
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )
}
