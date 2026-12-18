package app.hito.android.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalReduceMotion
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.MetadataHistory
import app.hito.kit.library.Track
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SourceHistoryCard(
    track: Track,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    var page by remember(track.id) { mutableStateOf<MetadataHistory.Page?>(null) }
    var older by remember(track.id) { mutableStateOf(false) }
    var busy by remember(track.id) { mutableStateOf(false) }
    var problem by remember(track.id) { mutableStateOf<String?>(null) }

    suspend fun load(before: Int?) {
        val currentApi = api ?: return
        busy = true
        try {
            page = MetadataHistory(api = currentApi).page(track.id, before = before)
            older = before != null
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "The source history didn't load. Pull to try again."
        } finally {
            busy = false
        }
    }

    LaunchedEffect(track.id, api) {
        load(before = null)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Where these details came from",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        if (older) {
            TextAction(title = "Latest observations") {
                scope.launch { load(before = null) }
            }
        }
        val currentPage = page
        if (currentPage != null) {
            if (currentPage.observations.isEmpty()) {
                Text(
                    text = "No source observations have been recorded yet.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }
            currentPage.observations.forEach { observation ->
                ObservationRow(
                    observation = observation,
                    selected = observation.id == currentPage.selected
                )
            }
            val next = currentPage.next
            if (next != null) {
                TextAction(
                    title = if (busy) "Loading…" else "Older observations",
                    modifier = Modifier.then(if (busy) Modifier else Modifier)
                ) {
                    if (!busy) {
                        scope.launch { load(before = next) }
                    }
                }
            }
        } else if (problem == null) {
            CircularProgressIndicator(color = HitoColors.Soft)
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
    }
}

@Composable
private fun ObservationRow(
    observation: MetadataHistory.Observation,
    selected: Boolean
) {
    val reduceMotion = LocalReduceMotion.current
    var showingTags by remember(observation.id) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (showingTags) 90f else 0f,
        label = "tagsChevron"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = observation.whenAt?.let { formatObservationTime(it) } ?: "Imported during upgrade",
            style = HitoTypography.caption,
            color = HitoColors.Quiet
        )
        Text(
            text = observation.heading,
            style = HitoTypography.bodyStrong,
            color = HitoColors.Text
        )
        Text(
            text = observation.summary,
            style = HitoTypography.small,
            color = HitoColors.Soft
        )
        if (selected) {
            Text(
                text = "Current metadata",
                style = HitoTypography.smallStrong,
                color = HitoColors.Focus
            )
        }
        when (val origin = observation.origin) {
            MetadataHistory.Origin.Legacy -> {
                Text(
                    text = "Original tag details were not recorded. The next successful scan can inspect them.",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
            is MetadataHistory.Origin.Provider -> {
                val recording = origin.recording
                if (recording != null) {
                    Text(
                        text = "Provider recording · $recording",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                val revision = origin.revision
                if (revision != null) {
                    Text(
                        text = "Provider revision · $revision",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
            }
            MetadataHistory.Origin.File -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable(role = Role.Button) { showingTags = !showingTags }
                            .semantics {
                                stateDescription = if (showingTags) "Expanded" else "Collapsed"
                            },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HitoIcon(
                            name = "chevron-right",
                            size = 14.dp,
                            tint = HitoColors.Focus,
                            modifier = Modifier.rotate(if (reduceMotion) (if (showingTags) 90f else 0f) else chevronRotation)
                        )
                        Text(
                            text = "Inspected tags",
                            style = HitoTypography.smallStrong,
                            color = HitoColors.Focus
                        )
                    }
                    if (reduceMotion) {
                        if (showingTags) {
                            InspectedTagList(observation.tags)
                        }
                    } else {
                        AnimatedVisibility(visible = showingTags) {
                            InspectedTagList(observation.tags)
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(top = 8.dp),
            thickness = 1.dp,
            color = HitoColors.BarLine
        )
    }
}

@Composable
private fun InspectedTagList(tags: List<MetadataHistory.Tag>) {
    Column(
        modifier = Modifier.padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tags.forEach { tag ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = tag.label,
                    style = HitoTypography.small,
                    color = HitoColors.Quiet,
                    modifier = Modifier.width(96.dp)
                )
                val value = tag.value
                if (value != null) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = value,
                            style = HitoTypography.small,
                            color = HitoColors.Text
                        )
                        val place = tag.place
                        if (place != null) {
                            Text(
                                text = place,
                                style = HitoTypography.caption,
                                color = HitoColors.Quiet
                            )
                        }
                    }
                } else {
                    Text(
                        text = "No tag",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun formatObservationTime(instant: Instant): String {
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault())
    return formatter.format(instant)
}
