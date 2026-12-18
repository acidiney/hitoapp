package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.ArtistCandidate
import app.hito.kit.catalog.ArtistProfile
import app.hito.kit.catalog.ArtistReview
import app.hito.kit.catalog.MetadataProvider
import app.hito.kit.plugins.Plugins
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistSheet(
    recordingId: String,
    credit: String?,
    onDismiss: () -> Unit,
    onChosen: () -> Unit
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var providers by remember(recordingId) { mutableStateOf<List<MetadataProvider>?>(null) }
    var provider by remember(recordingId) { mutableStateOf<MetadataProvider?>(null) }
    var session by remember(recordingId) { mutableStateOf<ArtistReview.Session?>(null) }
    var query by remember(recordingId) { mutableStateOf(credit ?: "") }
    var candidates by remember(recordingId) { mutableStateOf<List<ArtistCandidate>?>(null) }
    var picked by remember(recordingId) { mutableStateOf<ArtistCandidate?>(null) }
    var profile by remember(recordingId) { mutableStateOf<ArtistProfile?>(null) }
    var working by remember(recordingId) { mutableStateOf(false) }
    var problem by remember(recordingId) { mutableStateOf<String?>(null) }
    var providerMenuExpanded by remember(recordingId) { mutableStateOf(false) }

    suspend fun use(chosen: MetadataProvider) {
        val currentApi = api ?: return
        provider = chosen
        session = null
        candidates = null
        problem = null
        working = true
        try {
            session = ArtistReview(api = currentApi).start(recording = recordingId, provider = chosen)
        } catch (error: CancellationException) {
            throw error
        } catch (reason: ArtistReview.Problem) {
            problem = reason.message
        } catch (error: Exception) {
            problem = "${chosen.name} can't be used for this album right now."
            model.handle(error)
        } finally {
            working = false
        }
    }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            val names = try {
                Plugins(api = currentApi).load().connections.associate { it.id to it.name }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyMap()
            }
            val found = ArtistReview(api = currentApi).providers(named = names)
            providers = found
            found.firstOrNull()?.let { use(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            providers = emptyList()
            problem = "Metadata providers didn't load. Close this and try again."
            model.handle(error)
        }
    }

    fun find() {
        val currentApi = api ?: return
        val currentSession = session ?: return
        scope.launch {
            problem = null
            candidates = null
            working = true
            try {
                val (next, found) = ArtistReview(api = currentApi).search(query, inSession = currentSession)
                session = next
                candidates = found
            } catch (error: CancellationException) {
                throw error
            } catch (reason: ArtistReview.Problem) {
                problem = reason.message
            } catch (error: Exception) {
                problem = "The search didn't finish. Try again."
                model.handle(error)
            } finally {
                working = false
            }
        }
    }

    fun open(candidate: ArtistCandidate) {
        val currentApi = api ?: return
        val currentSession = session ?: return
        scope.launch {
            problem = null
            working = true
            try {
                val (next, shown) = ArtistReview(api = currentApi).preview(candidate, inSession = currentSession)
                session = next
                picked = candidate
                profile = shown
            } catch (error: CancellationException) {
                throw error
            } catch (reason: ArtistReview.Problem) {
                problem = reason.message
            } catch (error: Exception) {
                problem = "This artist didn't load. Try again."
                model.handle(error)
            } finally {
                working = false
            }
        }
    }

    fun confirm(candidate: ArtistCandidate) {
        val currentApi = api ?: return
        val currentSession = session ?: return
        scope.launch {
            problem = null
            working = true
            try {
                ArtistReview(api = currentApi).confirm(candidate, inSession = currentSession)
                onChosen()
                onDismiss()
            } catch (error: CancellationException) {
                throw error
            } catch (reason: ArtistReview.Problem) {
                problem = reason.message
            } catch (error: Exception) {
                problem = "The artist wasn't saved. Try again."
                model.handle(error)
            } finally {
                working = false
            }
        }
    }

    LaunchedEffect(recordingId, api) {
        if (query.isEmpty()) query = credit ?: ""
        load()
    }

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
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Choose the artist",
                    style = HitoTypography.title,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Hito uses the artist to find this album's editions.",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
            val currentProfile = profile
            val currentPicked = picked
            if (currentProfile != null && currentPicked != null) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(HitoColors.Tile),
                            contentAlignment = Alignment.Center
                        ) {
                            HitoIcon(
                                name = "person",
                                size = 24.dp,
                                tint = HitoColors.Quiet
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = currentProfile.name,
                                style = HitoTypography.bodyStrong,
                                color = HitoColors.Text
                            )
                            val sub = listOfNotNull(
                                currentProfile.detail,
                                provider?.let { "From ${it.name}" }
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                Text(
                                    text = sub,
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                            }
                        }
                    }
                    if (credit != null) {
                        Text(
                            text = "Your files credit $credit.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                    PrimaryButton(
                        title = "Use this artist",
                        busyTitle = "Saving artist…",
                        busy = working,
                        enabled = !working,
                        onClick = { confirm(currentPicked) }
                    )
                }
            } else {
                val currentProviders = providers
                if (currentProviders == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = HitoColors.Soft)
                    }
                } else if (currentProviders.isEmpty()) {
                    Text(
                        text = "No metadata provider is on for your account, so there's no artist to choose from.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                } else {
                    if (currentProviders.size > 1) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, HitoColors.Line, CircleShape)
                                    .clickable(enabled = !working, role = Role.Button) {
                                        providerMenuExpanded = true
                                    }
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Provider",
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                                Text(
                                    text = provider?.name ?: "Choose",
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text
                                )
                                HitoIcon(
                                    name = "chevron-down",
                                    size = 14.dp,
                                    tint = HitoColors.Text
                                )
                            }
                            DropdownMenu(
                                expanded = providerMenuExpanded,
                                onDismissRequest = { providerMenuExpanded = false },
                                containerColor = HitoColors.Menu
                            ) {
                                currentProviders.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.name, color = HitoColors.Text) },
                                        onClick = {
                                            providerMenuExpanded = false
                                            scope.launch { use(option) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(HitoColors.Ground)
                            .border(1.dp, HitoColors.Line, RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HitoIcon(
                            name = "search",
                            size = 20.dp,
                            tint = HitoColors.Quiet
                        )
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                                cursorBrush = SolidColor(HitoColors.Focus),
                                keyboardOptions = KeyboardOptions(
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Search
                                ),
                                keyboardActions = KeyboardActions(onSearch = { find() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = "Artist name" }
                            )
                            if (query.isEmpty()) {
                                Text(
                                    text = "Artist name",
                                    style = HitoTypography.body,
                                    color = HitoColors.Quiet
                                )
                            }
                        }
                    }
                    PrimaryButton(
                        title = "Search artists",
                        busyTitle = "Searching artists…",
                        busy = working && candidates == null,
                        enabled = !working && session != null && query.trim().isNotEmpty(),
                        onClick = { find() }
                    )
                    val currentCandidates = candidates
                    if (currentCandidates != null) {
                        if (currentCandidates.isEmpty()) {
                            Text(
                                text = "No artists found. Try another name.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                currentCandidates.forEach { candidate ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 56.dp)
                                            .clickable(enabled = !working, role = Role.Button) {
                                                open(candidate)
                                            }
                                            .padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = candidate.name,
                                                style = HitoTypography.bodyMedium,
                                                color = HitoColors.Text
                                            )
                                            val detail = candidate.detail
                                            if (detail != null) {
                                                Text(
                                                    text = detail,
                                                    style = HitoTypography.small,
                                                    color = HitoColors.Quiet,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        HitoIcon(
                                            name = "chevron-right",
                                            size = 16.dp,
                                            tint = HitoColors.Quiet
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val currentProblem = problem
            if (currentProblem != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF2A1B17))
                        .padding(12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = Color(0xFFF6D3CA)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(CircleShape)
                    .border(1.dp, HitoColors.Line, CircleShape)
                    .clickable(role = Role.Button) {
                        if (profile == null) {
                            onDismiss()
                        } else {
                            profile = null
                            picked = null
                            problem = null
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (profile == null) "Cancel" else "Back to results",
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Text
                )
            }
        }
    }
}
