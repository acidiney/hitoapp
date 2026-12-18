package app.hito.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.detail.ArtistSheet
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.admin.ReviewCandidate
import app.hito.kit.admin.ReviewItem
import app.hito.kit.admin.ReviewQueue
import app.hito.kit.api.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class ReviewListing(
    val items: List<ReviewItem>,
    val total: Int
) {
    constructor(page: Page<ReviewItem>) : this(
        items = page.items,
        total = page.total
    )
}

@Composable
fun ReviewQueueButton(
    onChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var waiting by remember { mutableStateOf<Int?>(null) }
    var dismissed by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }

    suspend fun count() {
        val currentApi = api ?: return
        val queue = ReviewQueue(currentApi)
        waiting = try {
            queue.waiting(offset = 0).total
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        dismissed = try {
            queue.dismissed(offset = 0).total
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            0
        }
    }

    LaunchedEffect(api) {
        count()
    }

    val currentWaiting = waiting
    if (currentWaiting != null && currentWaiting + dismissed > 0) {
        val label = if (currentWaiting > 0) {
            val noun = if (currentWaiting == 1) "artist needs" else "artists need"
            "$currentWaiting $noun review"
        } else {
            "Dismissed suggestions ($dismissed)"
        }
        Box(
            modifier = modifier
                .padding(vertical = 8.dp)
                .defaultMinSize(minHeight = 44.dp)
                .clip(CircleShape)
                .border(1.dp, HitoColors.Line, CircleShape)
                .clickable(role = Role.Button, onClick = { open = true })
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = HitoTypography.smallStrong.tnum(),
                color = HitoColors.Text
            )
        }
    }

    if (open) {
        ReviewQueueScreen(
            onChanged = onChanged,
            onDismiss = {
                open = false
                scope.launch { count() }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewQueueScreen(
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var waiting by remember { mutableStateOf<ReviewListing?>(null) }
    var dismissed by remember { mutableStateOf<ReviewListing?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf<ReviewItem?>(null) }

    suspend fun load() {
        val currentApi = api ?: return
        val queue = ReviewQueue(currentApi)
        try {
            waiting = ReviewListing(queue.waiting(offset = 0))
            failed = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
        }
        dismissed = try {
            ReviewListing(queue.dismissed(offset = 0))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun more(dismissedList: Boolean) {
        val currentApi = api ?: return
        val current = if (dismissedList) dismissed else waiting
        if (current == null) return
        val queue = ReviewQueue(currentApi)
        val next = try {
            if (dismissedList) {
                queue.dismissed(offset = current.items.size)
            } else {
                queue.waiting(offset = current.items.size)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
        val joined = ReviewListing(
            items = current.items + next.items,
            total = next.total
        )
        if (dismissedList) {
            dismissed = joined
        } else {
            waiting = joined
        }
    }

    suspend fun decide(item: ReviewItem, save: suspend (ReviewQueue) -> Unit) {
        val currentApi = api ?: return
        pending = item.id
        problem = null
        try {
            save(ReviewQueue(currentApi))
            onChanged()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "This decision could not be saved. Try again."
            model.handle(error)
        } finally {
            pending = null
        }
        load()
    }

    LaunchedEffect(api) {
        load()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Ground,
        contentColor = HitoColors.Text,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp, bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Line)
            )
        }
    ) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Artists to review",
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                TextAction(title = "Close", horizontalPadding = 8.dp, onClick = onDismiss)
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Text(
                        text = "Hito could not decide these credits on its own. Confirming an artist applies it to the tracks of that credit that have no artist yet.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                val currentProblem = problem
                if (currentProblem != null) {
                    item {
                        Text(
                            text = currentProblem,
                            style = HitoTypography.small,
                            color = HitoColors.Warning
                        )
                    }
                }

                if (failed) {
                    item {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "The review queue didn't load.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                            TextAction(title = "Try again") {
                                scope.launch { load() }
                            }
                        }
                    }
                } else {
                    val loadedWaiting = waiting
                    if (loadedWaiting == null) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 80.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = HitoColors.Soft,
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }
                    } else {
                        items(loadedWaiting.items, key = { "waiting-${it.id}" }) { item ->
                            WaitingReviewRow(
                                item = item,
                                isPending = pending == item.id,
                                anyPending = pending != null,
                                onSearch = { searching = item },
                                onConfirm = { candidate ->
                                    scope.launch {
                                        decide(item) {
                                            it.confirm(credit = item.id, artist = candidate.providerArtistId)
                                        }
                                    }
                                },
                                onDismissSuggestion = {
                                    scope.launch {
                                        decide(item) {
                                            it.dismiss(credit = item.id, artist = null)
                                        }
                                    }
                                }
                            )
                        }
                        if (loadedWaiting.items.size < loadedWaiting.total) {
                            item {
                                TextAction(title = "Show more") {
                                    scope.launch { more(dismissedList = false) }
                                }
                            }
                        }
                    }
                }

                val loadedDismissed = dismissed
                if (loadedDismissed != null && loadedDismissed.total > 0) {
                    item {
                        Column(
                            modifier = Modifier.padding(top = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Dismissed suggestions (${loadedDismissed.total})",
                                style = HitoTypography.section.tnum(),
                                color = HitoColors.Text,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "You said these were not the right artist. Restoring offers them again for confirmation.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                        }
                    }
                    items(loadedDismissed.items, key = { "dismissed-${it.id}" }) { item ->
                        DismissedReviewRow(
                            item = item,
                            anyPending = pending != null,
                            onRestoreCandidate = { candidate ->
                                scope.launch {
                                    decide(item) {
                                        it.restore(credit = item.id, artist = candidate.providerArtistId)
                                    }
                                }
                            },
                            onRestoreAll = {
                                scope.launch {
                                    decide(item) {
                                        it.restore(credit = item.id, artist = null)
                                    }
                                }
                            }
                        )
                    }
                    if (loadedDismissed.items.size < loadedDismissed.total) {
                        item {
                            TextAction(title = "Show more") {
                                scope.launch { more(dismissedList = true) }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    val searchingItem = searching
    val recordingId = searchingItem?.searchRecordingId
    if (searchingItem != null && recordingId != null) {
        ArtistSheet(
            recordingId = recordingId,
            credit = searchingItem.name,
            onDismiss = { searching = null },
            onChosen = {
                onChanged()
                scope.launch { load() }
            }
        )
    }
}

@Composable
private fun WaitingReviewRow(
    item: ReviewItem,
    isPending: Boolean,
    anyPending: Boolean,
    onSearch: () -> Unit,
    onConfirm: (ReviewCandidate) -> Unit,
    onDismissSuggestion: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Text
                )
                Text(
                    text = item.tracks,
                    style = HitoTypography.small.tnum(),
                    color = HitoColors.Quiet
                )
            }
            if (isPending) {
                CircularProgressIndicator(
                    color = HitoColors.Soft,
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
            }
        }

        if (item.needsSearch) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "No match found automatically",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
                if (item.searchRecordingId != null) {
                    TextAction(
                        title = "Search",
                        modifier = Modifier.semantics { contentDescription = "Search for ${item.name}" },
                        onClick = onSearch
                    )
                }
            }
        }

        item.candidates.forEach { candidate ->
            ReviewCandidateRow(
                candidate = candidate,
                actionLabel = "Confirm",
                accessibilityText = "Confirm ${candidate.label}, for ${item.name}",
                disabled = anyPending,
                onClick = { onConfirm(candidate) }
            )
        }

        if (!item.needsSearch) {
            Text(
                text = "None of these",
                style = HitoTypography.smallMedium,
                color = HitoColors.Focus,
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .alpha(if (anyPending) 0.5f else 1f)
                    .clickable(
                        enabled = !anyPending,
                        role = Role.Button,
                        onClickLabel = "None of these for ${item.name}",
                        onClick = onDismissSuggestion
                    )
                    .semantics { contentDescription = "None of these for ${item.name}" }
                    .padding(vertical = 10.dp)
            )
        }

        HorizontalDivider(thickness = 1.dp, color = HitoColors.Line)
    }
}

@Composable
private fun DismissedReviewRow(
    item: ReviewItem,
    anyPending: Boolean,
    onRestoreCandidate: (ReviewCandidate) -> Unit,
    onRestoreAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column {
            Text(
                text = item.name,
                style = HitoTypography.bodyMedium,
                color = HitoColors.Text
            )
            Text(
                text = item.tracks,
                style = HitoTypography.small.tnum(),
                color = HitoColors.Quiet
            )
        }

        item.candidates.forEach { candidate ->
            ReviewCandidateRow(
                candidate = candidate,
                actionLabel = "Restore",
                accessibilityText = "Restore ${candidate.label}, for ${item.name}",
                disabled = anyPending,
                onClick = { onRestoreCandidate(candidate) }
            )
        }

        if (item.candidates.size > 1) {
            Text(
                text = "Restore all",
                style = HitoTypography.smallMedium,
                color = HitoColors.Focus,
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .alpha(if (anyPending) 0.5f else 1f)
                    .clickable(
                        enabled = !anyPending,
                        role = Role.Button,
                        onClick = onRestoreAll
                    )
                    .padding(vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun ReviewCandidateRow(
    candidate: ReviewCandidate,
    actionLabel: String,
    accessibilityText: String,
    disabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = candidate.details.ifEmpty { candidate.name },
            style = HitoTypography.small,
            color = HitoColors.Text,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .clip(CircleShape)
                .alpha(if (disabled) 0.5f else 1f)
                .border(1.dp, HitoColors.Line, CircleShape)
                .clickable(
                    enabled = !disabled,
                    role = Role.Button,
                    onClickLabel = accessibilityText,
                    onClick = onClick
                )
                .semantics { contentDescription = accessibilityText }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = actionLabel,
                style = HitoTypography.smallStrong,
                color = HitoColors.Text
            )
        }
    }
}
