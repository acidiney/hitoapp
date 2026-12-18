package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.StatusDot
import app.hito.android.core.stateLabel
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.player.LyricsSheet
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.TrackMetadata
import app.hito.kit.library.Track
import app.hito.kit.playback.TrackSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackScreen(
    track: Track,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val scope = rememberCoroutineScope()

    var refreshed by remember(track.id) { mutableStateOf<Track?>(null) }
    var choice by remember(track.id) { mutableStateOf<TrackSources.Choice?>(null) }
    var staged by remember(track.id) { mutableStateOf<String?>(null) }
    var saving by remember(track.id) { mutableStateOf(false) }
    var problem by remember(track.id) { mutableStateOf<String?>(null) }
    var details by remember(track.id) { mutableStateOf<TrackMetadata.Details?>(null) }
    var changingLyrics by remember(track.id) { mutableStateOf(false) }
    var refreshing by remember(track.id) { mutableStateOf(false) }

    val activeTrack = refreshed ?: track

    suspend fun load() {
        val currentApi = api ?: return
        try {
            choice = TrackSources(api = currentApi).load(activeTrack.id)
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "Sources couldn't load. Pull to try again."
        }
    }

    fun use() {
        val currentApi = api ?: return
        val selectedId = staged ?: return
        scope.launch {
            saving = true
            try {
                TrackSources(api = currentApi).choose(activeTrack.id, source = selectedId)
                staged = null
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (_: TrackSources.Problem.Changed) {
                problem = "This track's sources changed. Showing the latest."
            } catch (_: Exception) {
                problem = "The source choice wasn't saved. Try again."
            } finally {
                saving = false
            }
            load()
        }
    }

    fun reset(current: TrackSources.Choice) {
        val currentApi = api ?: return
        scope.launch {
            saving = true
            try {
                TrackSources(api = currentApi).reset(activeTrack.id, revision = current.revision)
                staged = null
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (_: TrackSources.Problem.Changed) {
                problem = "This track's sources changed. Showing the latest."
            } catch (_: Exception) {
                problem = "Automatic selection wasn't restored. Try again."
            } finally {
                saving = false
            }
            load()
        }
    }

    LaunchedEffect(activeTrack.id, api) {
        load()
    }

    fun chosenIn(currentChoice: TrackSources.Choice): String? =
        staged ?: if (currentChoice.mode == TrackSources.Mode.MANUAL) {
            currentChoice.entries.firstOrNull { it.selected }?.id
        } else {
            null
        }

    fun canUse(currentChoice: TrackSources.Choice): Boolean {
        if (saving) return false
        val selectedId = staged ?: return false
        return currentChoice.entries.none {
            it.id == selectedId && it.selected && currentChoice.mode == TrackSources.Mode.MANUAL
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Cover(
                    path = activeTrack.artworkPath,
                    size = 96.dp,
                    radius = 10.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = details?.title?.value ?: activeTrack.title,
                        style = HitoTypography.title,
                        color = HitoColors.Text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = details?.artist?.value ?: activeTrack.artist,
                        style = HitoTypography.body,
                        color = HitoColors.Soft,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusDot(track = activeTrack)
                        Text(
                            text = activeTrack.stateLabel,
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                    Row(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayAllButton(label = "Play") {
                            player?.play(listOf(activeTrack), at = 0, from = activeTrack.title)
                        }
                        if (player != null) {
                            val likedIds by player.likedIds.collectAsState()
                            val unlikedIds by player.unlikedIds.collectAsState()
                            val liked = likedIds.contains(activeTrack.id) ||
                                (activeTrack.liked && !unlikedIds.contains(activeTrack.id))
                            HitoIconButton(
                                icon = if (liked) "heart-filled" else "heart",
                                label = "Like",
                                glyph = 24.dp,
                                color = if (liked) HitoColors.Liked else HitoColors.Soft,
                                modifier = Modifier.semantics { selected = liked },
                                onClick = { player.toggleLike(activeTrack) }
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HitoColors.Field)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val currentChoice = choice
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Playback source",
                        style = HitoTypography.section,
                        color = HitoColors.Text,
                        modifier = Modifier.semantics { heading() }
                    )
                    if (currentChoice != null) {
                        Text(
                            text = currentChoice.modeLabel,
                            style = HitoTypography.small,
                            color = HitoColors.Quiet
                        )
                    }
                }
                if (saving) {
                    Text(
                        text = "Saving source choice…",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
                val currentProblem = problem
                if (currentProblem != null) {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = HitoColors.Warning,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                if (currentChoice != null) {
                    if (currentChoice.entries.isEmpty()) {
                        Text(
                            text = "No sources yet. Hito looks for one when the track plays.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                    Column {
                        currentChoice.entries.forEach { entry ->
                            SourceRow(
                                entry = entry,
                                chosen = chosenIn(currentChoice) == entry.id,
                                enabled = !saving && entry.selectable,
                                onChoose = { staged = entry.id }
                            )
                            if (entry.canPrepare) {
                                PrepareAudio(
                                    recording = activeTrack.id,
                                    source = entry.id,
                                    onPrepared = { scope.launch { load() } },
                                    modifier = Modifier.padding(start = 34.dp)
                                )
                            }
                        }
                    }
                    if (currentChoice.mode != TrackSources.Mode.AUTOMATIC ||
                        currentChoice.entries.size > 1 ||
                        staged != null
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (currentChoice.mode != TrackSources.Mode.AUTOMATIC) {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(enabled = !saving, role = Role.Button) {
                                            reset(currentChoice)
                                        }
                                        .padding(horizontal = 18.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Return to automatic",
                                        style = HitoTypography.bodyMedium,
                                        color = HitoColors.Text,
                                        maxLines = 1
                                    )
                                }
                            }
                            val usable = canUse(currentChoice)
                            Box(
                                modifier = Modifier
                                    .alpha(if (usable) 1f else 0.4f)
                            ) {
                                PlayAllButton(
                                    label = "Use source",
                                    onClick = { if (usable) use() }
                                )
                            }
                        }
                    }
                    val stagedId = staged
                    if (stagedId != null && currentChoice.entries.none { it.id == stagedId && it.selected }) {
                        Text(
                            text = "Selected, not saved yet. Use source to play from it.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    } else if (currentChoice.mode == TrackSources.Mode.AUTOMATIC && currentChoice.entries.size == 1) {
                        Text(
                            text = "Automatic picks the best ready source. With one source there is nothing to choose.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                } else if (problem == null) {
                    CircularProgressIndicator(color = HitoColors.Soft)
                }
            }

            FindAudioCard(
                track = activeTrack,
                prominent = !(choice?.entries?.any { it.ready } ?: activeTrack.isPlayable),
                onAttached = { updated ->
                    refreshed = updated
                    scope.launch { load() }
                }
            )

            if (choice?.entries?.any { !it.local } == true) {
                SavedCopyCard(track = activeTrack)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HitoColors.Field)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Lyrics",
                    style = HitoTypography.section,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Choose where this track's lyrics come from, or find a different match.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
                TextAction(title = "Lyrics for this track") {
                    changingLyrics = true
                }
            }

            TrackDetailsCard(
                track = activeTrack,
                details = details,
                onDetailsChange = { details = it }
            )

            CopiesCard(track = activeTrack)

            SourceHistoryCard(track = activeTrack)
        }
    }

    if (changingLyrics) {
        LyricsSheet(
            track = activeTrack,
            onChanged = {},
            onDismiss = { changingLyrics = false }
        )
    }
}

@Composable
private fun SourceRow(
    entry: TrackSources.Entry,
    chosen: Boolean,
    enabled: Boolean,
    onChoose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onChoose)
            .padding(vertical = 10.dp)
            .semantics { selected = chosen },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .border(
                    width = 1.5.dp,
                    color = if (chosen) HitoColors.Focus else HitoColors.Quiet,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (chosen) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Focus)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.primary,
                style = HitoTypography.bodyStrong,
                color = HitoColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = entry.secondary,
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SourceChip(
                    text = entry.state,
                    color = if (entry.ready) HitoColors.Soft else HitoColors.Warning
                )
                if (entry.pinned) {
                    SourceChip(text = "Pinned", color = HitoColors.Focus)
                }
                if (entry.bestGuess) {
                    SourceChip(text = "Best guess", color = HitoColors.Warning)
                }
            }
        }
        Spacer(modifier = Modifier.size(0.dp))
    }
}

@Composable
private fun SourceChip(
    text: String,
    color: Color
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, color.copy(alpha = 0.6f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = HitoTypography.caption,
            color = color
        )
    }
}
