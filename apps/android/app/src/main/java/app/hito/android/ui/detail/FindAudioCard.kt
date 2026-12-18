package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.library.Track
import app.hito.kit.playback.SourceAttachment
import app.hito.kit.plugins.PluginConnection
import app.hito.kit.plugins.PluginResult
import app.hito.kit.plugins.Plugins
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class ReviewingMatch(
    val candidate: SourceAttachment.Candidate,
    val review: SourceAttachment.Review,
    val service: String
)

@Composable
fun FindAudioCard(
    track: Track,
    prominent: Boolean,
    onAttached: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var services by remember(track.id) { mutableStateOf<List<PluginConnection>?>(null) }
    var service by remember(track.id) { mutableStateOf<PluginConnection?>(null) }
    var links by remember(track.id) { mutableStateOf<List<PluginConnection>>(emptyList()) }
    var link by remember(track.id) { mutableStateOf("") }
    var query by remember(track.id) { mutableStateOf("") }
    var results by remember(track.id) { mutableStateOf<List<PluginResult>>(emptyList()) }
    var searched by remember(track.id) { mutableStateOf(false) }
    var busy by remember(track.id) { mutableStateOf(false) }
    var problem by remember(track.id) { mutableStateOf<String?>(null) }
    var reviewing by remember(track.id) { mutableStateOf<ReviewingMatch?>(null) }
    var done by remember(track.id) { mutableStateOf(false) }

    val linkService: PluginConnection? = links.firstOrNull { it.id == service?.id } ?: links.firstOrNull()

    fun sameTrack(hit: PluginResult): Boolean =
        SourceAttachment.compare(saved = track.durationMs, candidate = hit.durationMs)?.close == true &&
            SourceAttachment.artist(hit.artist)?.lowercase() == track.artist.trim().lowercase()

    fun open() {
        val currentApi = api ?: return
        scope.launch {
            busy = true
            try {
                val connections = Plugins(api = currentApi).load().connections.filter { "sources" in it.capabilities }
                val found = connections.filter { "search" in it.capabilities }
                links = connections.filter { "source_links" in it.capabilities }
                services = found
                service = found.firstOrNull()
                query = "${track.title} ${track.artist}"
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                problem = PluginTrouble.message(error, "Your services couldn't load. Try again.")
            } finally {
                busy = false
            }
        }
    }

    fun find() {
        val currentApi = api ?: return
        val currentService = service ?: return
        val trimmed = query.trim()
        if (trimmed.isEmpty() || busy) return
        scope.launch {
            busy = true
            try {
                results = Plugins(api = currentApi).search(
                    currentService.id,
                    revision = currentService.revision,
                    query = trimmed
                )
                searched = true
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                results = emptyList()
                problem = PluginTrouble.message(error, "${currentService.name} didn't answer. Try again.")
            } finally {
                busy = false
            }
        }
    }

    fun lookup() {
        val currentApi = api ?: return
        val source = linkService ?: return
        val reference = link.trim()
        if (reference.isEmpty() || busy) return
        scope.launch {
            busy = true
            try {
                val attachment = SourceAttachment(api = currentApi)
                val candidate = attachment.lookup(
                    recording = track.id,
                    installationId = source.id,
                    revision = source.revision,
                    reference = reference
                )
                reviewing = ReviewingMatch(
                    candidate = candidate,
                    review = attachment.review(track.id, candidate),
                    service = source.name
                )
                link = ""
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (refused: SourceAttachment.Problem) {
                problem = refused.messageText
            } catch (error: Exception) {
                problem = PluginTrouble.message(error, "${source.name} couldn't look up that link. Try again.")
            } finally {
                busy = false
            }
        }
    }

    fun review(hit: PluginResult) {
        val currentApi = api ?: return
        val currentService = service ?: return
        scope.launch {
            busy = true
            val candidate = SourceAttachment.Candidate(
                installationId = currentService.id,
                installationRevision = currentService.revision,
                providerRecordingId = hit.id
            )
            try {
                reviewing = ReviewingMatch(
                    candidate = candidate,
                    review = SourceAttachment(api = currentApi).review(track.id, candidate),
                    service = currentService.name
                )
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (refused: SourceAttachment.Problem) {
                problem = refused.messageText
            } catch (error: Exception) {
                problem = PluginTrouble.message(error, "This match couldn't be reviewed. Try another one.")
            } finally {
                busy = false
            }
        }
    }

    fun add(item: ReviewingMatch) {
        val currentApi = api ?: return
        scope.launch {
            busy = true
            try {
                val updated = SourceAttachment(api = currentApi).attach(
                    track.id,
                    item.candidate,
                    stamp = item.review.stamp
                )
                reviewing = null
                results = emptyList()
                done = true
                problem = null
                onAttached(updated)
            } catch (error: CancellationException) {
                throw error
            } catch (refused: SourceAttachment.Problem) {
                reviewing = null
                problem = refused.messageText
            } catch (error: Exception) {
                reviewing = null
                problem = PluginTrouble.message(error, "This source could not be added to the saved track.")
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (prominent) "Find audio" else "Add another source",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = "Find audio through your connected music services and review the match before adding it to this saved track.",
            style = HitoTypography.small,
            color = HitoColors.Soft
        )
        val currentServices = services
        if (currentServices == null) {
            PrimaryButton(
                title = "Find a source",
                busyTitle = "Loading services…",
                busy = busy,
                enabled = !busy,
                onClick = { open() }
            )
        } else if (currentServices.isEmpty() && links.isEmpty()) {
            Text(
                text = "No connected service offers both music search and audio sources. Connect a music service in Plugins.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        } else {
            if (currentServices.isNotEmpty()) {
                if (currentServices.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        currentServices.forEach { option ->
                            val selected = option.id == service?.id
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) HitoColors.Text else HitoColors.Raised)
                                    .clickable(role = Role.RadioButton) {
                                        service = option
                                        results = emptyList()
                                        searched = false
                                    }
                                    .semantics { this.selected = selected }
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = option.name,
                                    style = HitoTypography.smallMedium,
                                    color = if (selected) HitoColors.Ground else HitoColors.Text
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Raised)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                            cursorBrush = SolidColor(HitoColors.Focus),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(onSearch = { find() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Track or artist" }
                        )
                        if (query.isEmpty()) {
                            Text(
                                text = "Track or artist",
                                style = HitoTypography.body,
                                color = HitoColors.Quiet
                            )
                        }
                    }
                    val canSearch = !busy && query.trim().isNotEmpty()
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .alpha(if (canSearch) 1f else 0.4f)
                            .clip(CircleShape)
                            .clickable(enabled = canSearch, role = Role.Button) { find() }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Search",
                            style = HitoTypography.bodyMedium,
                            color = HitoColors.Focus
                        )
                    }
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
                if (busy && reviewing == null) {
                    CircularProgressIndicator(color = HitoColors.Soft)
                }
                results.forEach { hit ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = hit.title,
                                style = HitoTypography.bodyStrong,
                                color = HitoColors.Text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val facts = listOfNotNull(
                                SourceAttachment.artist(hit.artist),
                                hit.durationMs?.let { SourceAttachment.clock(it) },
                                service?.name
                            )
                            Text(
                                text = facts.joinToString(" · "),
                                style = HitoTypography.small.tnum(),
                                color = HitoColors.Quiet,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (sameTrack(hit)) {
                                Text(
                                    text = "Same length and artist",
                                    style = HitoTypography.caption,
                                    color = HitoColors.Focus
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !busy, role = Role.Button) { review(hit) }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Review match",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.Focus
                            )
                        }
                    }
                }
                if (searched && results.isEmpty() && !busy && problem == null) {
                    Text(
                        text = "No matching tracks. Try another track or artist.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
            }
            if (links.isNotEmpty()) {
                val serviceName = linkService?.name
                if (serviceName != null) {
                    Text(
                        text = if (currentServices.isNotEmpty()) {
                            "Not in the search results? Paste a link from $serviceName."
                        } else {
                            "Paste a link from $serviceName."
                        },
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Raised)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = link,
                            onValueChange = { link = it },
                            singleLine = true,
                            textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                            cursorBrush = SolidColor(HitoColors.Focus),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(onGo = { lookup() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Paste a link" }
                        )
                        if (link.isEmpty()) {
                            Text(
                                text = "Paste a link",
                                style = HitoTypography.body,
                                color = HitoColors.Quiet
                            )
                        }
                    }
                    val canLookup = !busy && link.trim().isNotEmpty()
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .alpha(if (canLookup) 1f else 0.4f)
                            .clip(CircleShape)
                            .clickable(enabled = canLookup, role = Role.Button) { lookup() }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Look up link",
                            style = HitoTypography.bodyMedium,
                            color = HitoColors.Focus
                        )
                    }
                }
                if (currentServices.isEmpty()) {
                    val currentProblem = problem
                    if (currentProblem != null) {
                        Text(
                            text = currentProblem,
                            style = HitoTypography.small,
                            color = HitoColors.Warning,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    if (busy && reviewing == null) {
                        CircularProgressIndicator(color = HitoColors.Soft)
                    }
                }
            }
        }
        if ((currentServices == null || (currentServices.isEmpty() && links.isEmpty())) && problem != null) {
            Text(
                text = problem ?: "",
                style = HitoTypography.small,
                color = HitoColors.Warning,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        if (done) {
            Text(
                text = "Source added to this track.",
                style = HitoTypography.small,
                color = HitoColors.Focus
            )
        }
    }

    val item = reviewing
    if (item != null) {
        ReviewMatchSheet(
            track = track,
            service = item.service,
            review = item.review,
            busy = busy,
            onDismiss = { reviewing = null },
            onConfirm = { add(item) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewMatchSheet(
    track: Track,
    service: String,
    review: SourceAttachment.Review,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Field,
        contentColor = HitoColors.Text
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Review match",
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                Spacer(modifier = Modifier.weight(1f))
                HitoIconButton(
                    icon = "close",
                    label = "Close",
                    onClick = onDismiss
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Spacer(modifier = Modifier.weight(0.6f))
                    Text(
                        text = "Your track",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = service.ifEmpty { "Match" },
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.weight(1f)
                    )
                }
                ComparisonRow("Title", track.title, review.title)
                ComparisonRow("Artist", track.artist, review.artist ?: "Unknown")
                ComparisonRow(
                    "Length",
                    SourceAttachment.clock(track.durationMs),
                    review.durationMs?.let { SourceAttachment.clock(it) } ?: "Unknown"
                )
                val album = review.album
                if (album != null) {
                    ComparisonRow("Album", track.album ?: "—", album)
                }
            }
            val comparison = SourceAttachment.compare(saved = track.durationMs, candidate = review.durationMs)
            if (comparison != null) {
                Text(
                    text = comparison.text,
                    style = HitoTypography.small,
                    color = if (comparison.close) HitoColors.Focus else HitoColors.Warning
                )
            }
            Text(
                text = "Adding this source lets Hito play this saved track from ${service.ifEmpty { "the service" }}. Your track's details stay as they are.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .border(1.dp, HitoColors.Line, CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Cancel",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Text
                    )
                }
                PrimaryButton(
                    title = "Add source",
                    busyTitle = "Adding…",
                    busy = busy,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm
                )
            }
        }
    }
}

@Composable
private fun ComparisonRow(name: String, mine: String, theirs: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = name,
            style = HitoTypography.smallStrong,
            color = HitoColors.Quiet,
            modifier = Modifier.weight(0.6f)
        )
        Text(
            text = mine,
            style = HitoTypography.small.tnum(),
            color = HitoColors.Text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = theirs,
            style = HitoTypography.small.tnum(),
            color = HitoColors.Text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
