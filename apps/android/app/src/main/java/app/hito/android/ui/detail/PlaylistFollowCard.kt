package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.settings.ConnectSheet
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.PlaylistFollowing
import app.hito.kit.plugins.PluginOffer
import app.hito.kit.plugins.Plugins
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun PlaylistFollowCard(
    playlistId: String,
    onChanged: suspend () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var follow by remember(playlistId) { mutableStateOf<PlaylistFollowing.Follow?>(null) }
    var statusProblem by remember(playlistId) { mutableStateOf<String?>(null) }
    var refreshProblem by remember(playlistId) { mutableStateOf<String?>(null) }
    var resumeProblem by remember(playlistId) { mutableStateOf<String?>(null) }
    var attempt by remember(playlistId) { mutableStateOf<String?>(null) }
    var refreshing by remember(playlistId) { mutableStateOf(false) }
    var resuming by remember(playlistId) { mutableStateOf(false) }
    var waiting by remember(playlistId) { mutableStateOf(false) }
    var reconnecting by remember(playlistId) { mutableStateOf<PluginOffer?>(null) }
    var finding by remember(playlistId) { mutableStateOf(false) }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            val next = PlaylistFollowing(api = currentApi).status(playlistId)
            val previous = follow
            follow = next
            statusProblem = null
            val finished = waiting && !next.busy
            if (!next.busy) {
                waiting = false
            }
            if (finished || (previous != null && previous.contentRevision != next.contentRevision)) {
                onChanged()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            statusProblem = "Hito couldn't check this playlist. Try again."
        }
    }

    fun refresh() {
        val currentApi = api ?: return
        scope.launch {
            val request = attempt ?: UUID.randomUUID().toString().lowercase()
            attempt = request
            refreshing = true
            try {
                PlaylistFollowing(api = currentApi).refresh(playlistId, request = request)
                attempt = null
                refreshProblem = null
                waiting = true
            } catch (error: CancellationException) {
                throw error
            } catch (_: PlaylistFollowing.Problem.Busy) {
                attempt = null
                refreshProblem = null
                waiting = true
            } catch (_: Exception) {
                refreshProblem = "Hito couldn't ask for an update. Try again."
            } finally {
                refreshing = false
            }
            load()
        }
    }

    fun reconnect(serviceId: String) {
        val currentApi = api ?: return
        scope.launch {
            finding = true
            try {
                val offer = Plugins(api = currentApi).load().available.firstOrNull { it.id == serviceId }
                reconnecting = offer
                resumeProblem = if (offer == null) {
                    "This plugin isn't offered to connect right now. Try again later."
                } else {
                    null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                resumeProblem = "Hito couldn't open the plugin. Try again."
            } finally {
                finding = false
            }
        }
    }

    fun resume(current: PlaylistFollowing.Follow) {
        val sync = model.accountSync ?: return
        scope.launch {
            resuming = true
            try {
                PlaylistFollowing(api = sync.api).resume(playlistId, current, device = sync.device)
                resumeProblem = null
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                resumeProblem = "Updates didn't resume. Try again."
            } finally {
                resuming = false
            }
            load()
        }
    }

    LaunchedEffect(playlistId, api) {
        while (isActive) {
            load()
            val pauseMs = if (statusProblem == null && follow?.busy == true) 1000L else 30_000L
            delay(pauseMs)
        }
    }

    val currentFollow = follow
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Playlist updates",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        if (currentFollow != null) {
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(followStateTone(currentFollow.state))
                )
                Text(
                    text = currentFollow.state.label,
                    style = HitoTypography.smallStrong,
                    color = HitoColors.Text
                )
                Text(
                    text = "· ${currentFollow.intervalLabel}",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                FollowTimeBlock("Last checked", currentFollow.lastChecked)
                FollowTimeBlock("Next check", currentFollow.nextCheck)
            }
            if (currentFollow.state == PlaylistFollowing.State.FAILED) {
                Text(
                    text = "The last update failed. Your saved entries remain available.",
                    style = HitoTypography.small,
                    color = HitoColors.Warning
                )
            }
            if (currentFollow.state == PlaylistFollowing.State.PAUSED) {
                val review = currentFollow.review
                if (review != null) {
                    Text(
                        text = review.sentence,
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text
                    )
                    review.changes.forEach { change ->
                        Column(
                            modifier = Modifier.semantics(mergeDescendants = true) {},
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = change.label,
                                style = HitoTypography.caption,
                                color = HitoColors.Quiet
                            )
                            Text(
                                text = "${PlaylistFollowing.Change.value(change.before)} → ${PlaylistFollowing.Change.value(change.after)}",
                                style = HitoTypography.small,
                                color = HitoColors.Text
                            )
                        }
                    }
                    if (review.removed) {
                        val reconnectServiceId = review.reconnectServiceId
                        Text(
                            text = if (reconnectServiceId == null) {
                                "Ask your administrator to offer ${review.connectionName} again, then connect it."
                            } else {
                                review.reconnectNote
                            },
                            style = HitoTypography.small,
                            color = HitoColors.Text
                        )
                        if (reconnectServiceId != null) {
                            PrimaryButton(
                                title = review.reconnectTitle,
                                busyTitle = "Opening…",
                                busy = finding,
                                enabled = !finding,
                                onClick = { reconnect(reconnectServiceId) }
                            )
                        }
                    }
                }
                Text(
                    text = "Your saved entries remain available.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
                if (review?.resumable == true) {
                    PrimaryButton(
                        title = "Resume updates",
                        busyTitle = "Resuming…",
                        busy = resuming,
                        enabled = !resuming,
                        onClick = { resume(currentFollow) }
                    )
                }
            }
        } else if (statusProblem == null) {
            Text(
                text = "Checking playlist updates…",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }
        Text(
            text = "Read-only playlist. Its provider updates its name, tracks and order. Tracks need an available source to play.",
            style = HitoTypography.small,
            color = HitoColors.Quiet
        )
        listOfNotNull(statusProblem, refreshProblem, resumeProblem).forEach { problem ->
            Text(
                text = problem,
                style = HitoTypography.small,
                color = HitoColors.Warning,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (statusProblem != null) {
                PlainFollowButton(
                    title = "Retry status check",
                    enabled = true,
                    onClick = { scope.launch { load() } }
                )
            } else if (attempt != null) {
                PlainFollowButton(
                    title = if (refreshing) "Asking…" else "Retry refresh request",
                    enabled = !refreshing && currentFollow?.state != PlaylistFollowing.State.PAUSED,
                    onClick = { refresh() }
                )
            } else {
                val canRefresh = currentFollow != null &&
                    !refreshing &&
                    !waiting &&
                    !currentFollow.busy &&
                    currentFollow.state != PlaylistFollowing.State.PAUSED
                val dimmed = currentFollow == null ||
                    currentFollow.busy ||
                    currentFollow.state == PlaylistFollowing.State.PAUSED
                Box(modifier = Modifier.alpha(if (dimmed) 0.5f else 1f)) {
                    PlainFollowButton(
                        title = if (refreshing) "Asking…" else "Refresh now",
                        enabled = canRefresh,
                        onClick = { refresh() }
                    )
                }
            }
        }
    }

    val offer = reconnecting
    if (offer != null) {
        ConnectSheet(
            offer = offer,
            onConnected = { scope.launch { load() } },
            onDismiss = { reconnecting = null }
        )
    }
}

@Composable
private fun PlainFollowButton(
    title: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(CircleShape)
            .border(1.dp, HitoColors.Line, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = HitoTypography.bodyMedium,
            color = HitoColors.Text
        )
    }
}

@Composable
private fun FollowTimeBlock(label: String, instant: Instant) {
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = HitoTypography.caption,
            color = HitoColors.Quiet
        )
        Text(
            text = friendlyFollowTime(instant),
            style = HitoTypography.small,
            color = HitoColors.Text
        )
    }
}

private fun followStateTone(state: PlaylistFollowing.State): Color = when (state) {
    PlaylistFollowing.State.READY -> HitoColors.Soft
    PlaylistFollowing.State.QUEUED, PlaylistFollowing.State.RUNNING -> HitoColors.Focus
    PlaylistFollowing.State.FAILED, PlaylistFollowing.State.PAUSED -> HitoColors.Warning
}

internal fun friendlyFollowTime(instant: Instant, now: Instant = Instant.now()): String {
    val zone = ZoneId.systemDefault()
    val zoned = instant.atZone(zone)
    val date = zoned.toLocalDate()
    val today = LocalDate.now(now.atZone(zone).zone)
    val timeText = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(zoned)
    return when {
        date == today -> "Today, $timeText"
        date == today.plusDays(1) -> "Tomorrow, $timeText"
        date == today.minusDays(1) -> "Yesterday, $timeText"
        date.year == today.year -> {
            val day = DateTimeFormatter.ofPattern("MMM d").format(zoned)
            "$day, $timeText"
        }
        else -> {
            val day = DateTimeFormatter.ofPattern("MMM d, yyyy").format(zoned)
            "$day, $timeText"
        }
    }
}
