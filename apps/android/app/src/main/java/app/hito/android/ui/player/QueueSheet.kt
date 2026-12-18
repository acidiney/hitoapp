package app.hito.android.ui.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import app.hito.android.core.Cover
import app.hito.android.player.HitoPlayer
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.library.ItemAction
import app.hito.kit.library.ItemMenu
import app.hito.kit.library.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    player: HitoPlayer,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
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
        QueueSheetContent(
            player = player,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun QueueSheetContent(
    player: HitoPlayer,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val queueState by player.queueState.collectAsState()
    val removed by player.removed.collectAsState()
    var showingPlayed by remember { mutableStateOf(false) }
    var confirmingClear by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Queue",
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.weight(1f))
            if (queueState.hasNext) {
                TextAction(
                    title = "Clear upcoming",
                    horizontalPadding = 12.dp,
                    onClick = { confirmingClear = true }
                )
            }
            HitoIconButton(
                icon = "close",
                label = "Close queue",
                glyph = 20.dp,
                onClick = onDismiss
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val current = queueState.current
            if (current != null) {
                item(key = "now_playing_label") {
                    Text(
                        text = "Now playing · stays when you clear",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                item(key = "now_playing_card") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp, bottom = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(HitoColors.Raised)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Cover(path = current.artworkPath, size = 44.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = current.title,
                                style = HitoTypography.bodyStrong,
                                color = HitoColors.Focus,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = current.artist,
                                style = HitoTypography.small,
                                color = HitoColors.Quiet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (queueState.played.isNotEmpty()) {
                item(key = "played_toggle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                role = Role.Button,
                                onClick = { showingPlayed = !showingPlayed }
                            )
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Played (${queueState.played.size})",
                            style = HitoTypography.label,
                            color = HitoColors.Quiet
                        )
                        HitoIcon(
                            name = if (showingPlayed) "chevron-down" else "chevron-right",
                            size = 16.dp,
                            tint = HitoColors.Quiet
                        )
                    }
                }
                if (showingPlayed) {
                    itemsIndexed(
                        items = queueState.played,
                        key = { index, track -> "played-$index-${track.id}" }
                    ) { _, track ->
                        QueueRow(
                            track = track,
                            player = player,
                            strong = false,
                            among = emptyList(),
                            played = true
                        )
                    }
                }
            }

            if (queueState.queued.isNotEmpty()) {
                item(key = "queued_label") {
                    Text(
                        text = "Queued by you · plays first",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                itemsIndexed(
                    items = queueState.queued,
                    key = { index, track -> "queued-$index-${track.id}" }
                ) { _, track ->
                    QueueRow(
                        track = track,
                        player = player,
                        strong = true,
                        among = queueState.queued
                    )
                }
            }

            if (queueState.upNext.isNotEmpty()) {
                item(key = "upnext_label") {
                    Text(
                        text = "Next from ${queueState.context ?: "this list"}",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                itemsIndexed(
                    items = queueState.upNext,
                    key = { index, track -> "upnext-$index-${track.id}" }
                ) { index, track ->
                    QueueRow(
                        track = track,
                        player = player,
                        strong = index == 0,
                        among = queueState.upNext
                    )
                }
            }

            if (!queueState.hasNext) {
                item(key = "empty_upcoming") {
                    Text(
                        text = "Nothing is queued after this track.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }

        val currentRemoved = removed
        if (currentRemoved != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HitoColors.Menu)
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Removed ${currentRemoved.track.title} from the queue",
                    style = HitoTypography.small,
                    color = HitoColors.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextAction(
                    title = "Undo",
                    horizontalPadding = 14.dp,
                    onClick = { player.undoRemove() }
                )
            }
        }

        Text(
            text = "Tap a track to play it. Tracks without a source are looked up when they come up.",
            style = HitoTypography.small,
            color = HitoColors.Quiet,
            modifier = Modifier.padding(end = 8.dp)
        )
    }

    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            containerColor = HitoColors.Menu,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Clear the queue?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "The track playing now keeps playing. Everything after it is removed from the queue.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingClear = false
                        player.clearUpcoming()
                    }
                ) {
                    Text(
                        text = "Clear upcoming",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) {
                    Text(
                        text = "Cancel",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Text
                    )
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueRow(
    track: Track,
    player: HitoPlayer,
    strong: Boolean,
    among: List<Track>,
    played: Boolean = false
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = { player.jump(track) },
                onLongClick = if (!played) {
                    { menuExpanded = true }
                } else {
                    null
                },
                onClickLabel = "Play ${track.title}"
            )
            .semantics {
                contentDescription = "Play ${track.title}, ${track.artist}"
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(path = track.artworkPath, size = 44.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = if (strong) HitoTypography.bodyStrong else HitoTypography.body,
                color = if (played) HitoColors.Soft else HitoColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!played) {
            Box {
                HitoIconButton(
                    icon = "more-vertical",
                    label = "Actions for ${track.title}: move up, move down, remove",
                    size = 44.dp,
                    glyph = 18.dp,
                    color = HitoColors.Quiet,
                    onClick = { menuExpanded = true }
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = HitoColors.Menu
                ) {
                    ItemMenu.queued.forEach { action ->
                        val enabled = when (action) {
                            ItemAction.MOVE_UP -> among.firstOrNull()?.id != track.id
                            ItemAction.MOVE_DOWN -> among.lastOrNull()?.id != track.id
                            else -> true
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = action.title,
                                    style = HitoTypography.body,
                                    color = if (action.isDestructive) HitoColors.Danger else HitoColors.Text
                                )
                            },
                            enabled = enabled,
                            colors = MenuDefaults.itemColors(
                                textColor = if (action.isDestructive) HitoColors.Danger else HitoColors.Text,
                                disabledTextColor = HitoColors.Quiet
                            ),
                            onClick = {
                                menuExpanded = false
                                when (action) {
                                    ItemAction.MOVE_UP -> player.move(track.id, -1)
                                    ItemAction.MOVE_DOWN -> player.move(track.id, 1)
                                    else -> player.remove(track)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
