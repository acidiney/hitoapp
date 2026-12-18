package app.hito.android.ui.player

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoApi
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.library.Track
import app.hito.kit.lyrics.LyricChoices
import app.hito.kit.playback.SourceAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    track: Track,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api = LocalHitoApi.current
    val player = LocalHitoPlayer.current
    val scope = rememberCoroutineScope()

    var choices by remember(track.id) { mutableStateOf<List<LyricChoices.Identity>?>(null) }
    var services by remember(track.id) { mutableStateOf<List<LyricChoices.Service>?>(null) }
    var selectedService by remember(track.id) { mutableStateOf<LyricChoices.Service?>(null) }
    var query by remember(track.id) { mutableStateOf("${track.title} ${track.artist}") }
    var matches by remember(track.id) { mutableStateOf<List<LyricChoices.Match>>(emptyList()) }
    var searched by remember(track.id) { mutableStateOf(false) }
    var busy by remember(track.id) { mutableStateOf(false) }
    var removingId by remember(track.id) { mutableStateOf<String?>(null) }
    var problem by remember(track.id) { mutableStateOf<String?>(null) }
    var reviewing by remember(track.id) { mutableStateOf<LyricChoices.Review?>(null) }
    var reloadNonce by remember(track.id) { mutableIntStateOf(0) }
    var automaticEnabled by remember(track.id, player?.account) {
        mutableStateOf(
            if (player != null) {
                LyricChoices.automaticEnabled(player.store, player.account)
            } else {
                true
            }
        )
    }

    LaunchedEffect(track.id, api, reloadNonce) {
        val currentApi = api ?: return@LaunchedEffect
        val lyrics = LyricChoices(currentApi)
        try {
            choices = lyrics.identities(track.id)
            if (services == null) {
                val loadedServices = lyrics.services(track.id)
                services = loadedServices
                selectedService = loadedServices.firstOrNull()
                query = "${track.title} ${track.artist}"
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = PluginTrouble.message(
                error,
                otherwise = "Lyric services didn't load. Close this and try again."
            )
            model.handle(error)
        }
    }

    fun performSearch() {
        val currentApi = api ?: return
        val currentService = selectedService ?: return
        val trimmed = query.trim()
        if (trimmed.isEmpty() || busy) return
        scope.launch {
            busy = true
            try {
                matches = LyricChoices(currentApi).search(track.id, currentService, query = trimmed)
                searched = true
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                matches = emptyList()
                problem = PluginTrouble.message(
                    error,
                    otherwise = "${currentService.label} didn't answer. Try again."
                )
            } finally {
                busy = false
            }
        }
    }

    fun reviewMatch(match: LyricChoices.Match) {
        val currentApi = api ?: return
        val currentService = selectedService ?: return
        if (busy) return
        scope.launch {
            busy = true
            try {
                reviewing = LyricChoices(currentApi).review(track.id, currentService, match)
                problem = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                problem = PluginTrouble.message(
                    error,
                    otherwise = "This match couldn't be checked. Try another one."
                )
            } finally {
                busy = false
            }
        }
    }

    fun keepMatch(review: LyricChoices.Review) {
        val currentApi = api ?: return
        val currentService = selectedService ?: return
        if (busy) return
        scope.launch {
            busy = true
            try {
                LyricChoices(currentApi).keep(track.id, currentService, review.match, stamp = review.stamp)
                reviewing = null
                matches = emptyList()
                searched = false
                problem = null
                reloadNonce += 1
                onChanged()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reviewing = null
                problem = PluginTrouble.message(
                    error,
                    otherwise = "These lyrics weren't saved. Try again."
                )
            } finally {
                busy = false
            }
        }
    }

    fun removeIdentity(identityId: String) {
        val currentApi = api ?: return
        if (removingId != null) return
        scope.launch {
            removingId = identityId
            try {
                LyricChoices(currentApi).remove(track.id, identity = identityId)
                problem = null
                reloadNonce += 1
                onChanged()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "The choice is still there. Try again."
            } finally {
                removingId = null
            }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = HitoColors.Field,
        contentColor = HitoColors.Text,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Line)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Lyrics for this track",
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                HitoIconButton(
                    icon = "close",
                    label = "Close",
                    onClick = onDismiss
                )
            }

            Text(
                text = "Choose where the lyrics come from, remove a choice you no longer want, or find a different match.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )

            if (player != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HitoColors.Raised)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Automatic lyrics",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Text(
                            text = "Look up lyrics automatically when no choice is saved.",
                            style = HitoTypography.small,
                            color = HitoColors.Quiet
                        )
                    }
                    Switch(
                        checked = automaticEnabled,
                        onCheckedChange = { enabled ->
                            automaticEnabled = enabled
                            LyricChoices.setAutomatic(enabled, player.store, player.account)
                            onChanged()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = HitoColors.OnAccent,
                            checkedTrackColor = HitoColors.Accent,
                            uncheckedThumbColor = HitoColors.Soft,
                            uncheckedTrackColor = HitoColors.Tile,
                            uncheckedBorderColor = HitoColors.Line
                        )
                    )
                }
            }

            val currentProblem = problem
            if (currentProblem != null) {
                Text(
                    text = currentProblem,
                    style = HitoTypography.small,
                    color = HitoColors.Warning
                )
            }

            val loadedChoices = choices
            if (!loadedChoices.isNullOrEmpty()) {
                Text(
                    text = "Lyrics from",
                    style = HitoTypography.label,
                    color = HitoColors.Quiet
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    loadedChoices.forEach { choice ->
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
                                    text = choice.label,
                                    style = HitoTypography.bodyStrong,
                                    color = HitoColors.Text
                                )
                                Text(
                                    text = choice.origin,
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                            }
                            val identityId = choice.identityId
                            if (identityId != null) {
                                val removingThis = removingId == identityId
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(
                                            enabled = removingId == null,
                                            role = Role.Button,
                                            onClick = { removeIdentity(identityId) }
                                        )
                                        .padding(horizontal = 8.dp)
                                        .semantics { contentDescription = "Remove ${choice.label}" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (removingThis) "Removing…" else "Remove",
                                        style = HitoTypography.smallStrong,
                                        color = HitoColors.Focus
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = "Find lyrics",
                style = HitoTypography.section,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )

            val loadedServices = services
            when {
                loadedServices != null && loadedServices.isEmpty() -> {
                    Text(
                        text = "No connected service offers lyrics. Connect a lyrics service in Plugins.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
                loadedServices != null -> {
                    if (loadedServices.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(HitoColors.Raised)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            loadedServices.forEach { item ->
                                val isSelected = selectedService?.id == item.id
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) HitoColors.Text else HitoColors.Raised)
                                        .clickable(
                                            role = Role.Tab,
                                            onClick = {
                                                selectedService = item
                                                matches = emptyList()
                                                searched = false
                                            }
                                        )
                                        .semantics { selected = isSelected },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = item.label,
                                        style = HitoTypography.smallMedium,
                                        color = if (isSelected) HitoColors.Stage else HitoColors.Text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .background(HitoColors.Raised)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                            singleLine = true,
                            cursorBrush = SolidColor(HitoColors.Focus),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (query.isEmpty()) {
                                        Text(
                                            text = "Track and artist",
                                            style = HitoTypography.body,
                                            color = HitoColors.Quiet
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                        val canSearch = !busy && query.trim().isNotEmpty()
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    enabled = canSearch,
                                    role = Role.Button,
                                    onClick = { performSearch() }
                                )
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (busy && reviewing == null) "Searching…" else "Search",
                                style = HitoTypography.bodyMedium,
                                color = if (canSearch) HitoColors.Focus else HitoColors.Quiet
                            )
                        }
                    }

                    matches.forEach { match ->
                        val detail = listOfNotNull(
                            SourceAttachment.artist(match.artist),
                            match.album,
                            match.durationMs?.let(SourceAttachment::clock)
                        ).joinToString(" · ")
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
                                    text = match.title,
                                    style = HitoTypography.bodyStrong,
                                    color = HitoColors.Text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (detail.isNotEmpty()) {
                                    Text(
                                        text = detail,
                                        style = HitoTypography.small.tnum(),
                                        color = HitoColors.Quiet,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        enabled = !busy,
                                        role = Role.Button,
                                        onClick = { reviewMatch(match) }
                                    )
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Review",
                                    style = HitoTypography.smallStrong,
                                    color = if (!busy) HitoColors.Focus else HitoColors.Quiet
                                )
                            }
                        }
                    }

                    if (searched && matches.isEmpty() && !busy) {
                        Text(
                            text = "No lyric matches. Try another track or artist.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }
                problem == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = HitoColors.Soft,
                            strokeWidth = 2.dp
                        )
                    }
                }
            }
        }
    }

    val currentReview = reviewing
    if (currentReview != null) {
        LyricReviewSheet(
            track = track,
            service = selectedService?.label ?: "",
            review = currentReview,
            busy = busy,
            onConfirm = { keepMatch(currentReview) },
            onDismiss = { reviewing = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricReviewSheet(
    track: Track,
    service: String,
    review: LyricChoices.Review,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Field,
        contentColor = HitoColors.Text,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Line)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Are these the lyrics you want?",
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                HitoIconButton(
                    icon = "close",
                    label = "Close",
                    onClick = onDismiss
                )
            }

            Text(
                text = "Check that this $service match is the same track. Nothing is saved until you choose.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Spacer(modifier = Modifier.width(64.dp))
                    Text(
                        text = "Saved track",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Match from $service",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.weight(1f)
                    )
                }
                ComparisonRow("Title", track.title, review.match.title)
                ComparisonRow(
                    "Artist",
                    track.artist,
                    SourceAttachment.artist(review.match.artist) ?: "Artist not listed"
                )
                ComparisonRow(
                    "Album",
                    track.album ?: "—",
                    review.match.album ?: "Album not listed"
                )
                ComparisonRow(
                    "Length",
                    SourceAttachment.clock(track.durationMs),
                    review.match.durationMs?.let(SourceAttachment::clock) ?: "Length not listed",
                    tabular = true
                )
            }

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
                    title = "Use these lyrics",
                    busyTitle = "Saving…",
                    busy = busy,
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm
                )
            }
        }
    }
}

@Composable
private fun ComparisonRow(
    name: String,
    mine: String,
    theirs: String,
    tabular: Boolean = false
) {
    val valueStyle = if (tabular) HitoTypography.small.tnum() else HitoTypography.small
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = name,
            style = HitoTypography.smallStrong,
            color = HitoColors.Quiet,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = mine,
            style = valueStyle,
            color = HitoColors.Text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = theirs,
            style = valueStyle,
            color = HitoColors.Text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
