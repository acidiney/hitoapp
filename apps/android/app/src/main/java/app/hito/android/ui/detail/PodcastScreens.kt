package app.hito.android.ui.detail

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.browse.PlayAllButton
import app.hito.android.ui.browse.TrackItemMenuSheet
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.library.Track
import app.hito.kit.media.Podcasts
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun PodcastsSection(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var subscriptions by remember { mutableStateOf<List<Podcasts.Subscription>?>(null) }
    var feed by remember { mutableStateOf("") }
    var attempt by remember { mutableStateOf<String?>(null) }
    var subscribing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loadProblem by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            subscriptions = Podcasts(api = currentApi).subscriptions()
            loadProblem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadProblem = "Hito could not check podcast updates. Your last checked subscriptions are still shown."
        }
    }

    fun subscribe() {
        val currentApi = api ?: return
        if (subscribing) return
        val address = feed.trim()
        if (address.isEmpty()) return
        if (address.encodeToByteArray().size > 2048) {
            problem = "Use a feed address of up to 2,048 bytes."
            return
        }
        scope.launch {
            val request = attempt ?: UUID.randomUUID().toString().lowercase()
            attempt = request
            subscribing = true
            try {
                Podcasts(api = currentApi).subscribe(feed = address, request = request)
                attempt = null
                feed = ""
                problem = null
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Podcasts.Problem.Rejected) {
                attempt = null
                problem = "Hito rejected the subscription request. Check the feed address and try again."
            } catch (_: Exception) {
                problem = "Hito could not confirm the subscription. Retry the same request to recover its result."
            } finally {
                subscribing = false
            }
        }
    }

    LaunchedEffect(api) {
        load()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HitoColors.Field)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Subscribe to a podcast",
                style = HitoTypography.section,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Subscribe with a feed address to follow a show. New episodes appear on its page after a feed check.",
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
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Raised)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = feed,
                        onValueChange = {
                            feed = it
                            attempt = null
                        },
                        singleLine = true,
                        textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                        cursorBrush = SolidColor(HitoColors.Focus),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { subscribe() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Feed address" }
                    )
                    if (feed.isEmpty()) {
                        Text(
                            text = "Feed address",
                            style = HitoTypography.body,
                            color = HitoColors.Quiet
                        )
                    }
                }
                val canSubscribe = !subscribing && feed.trim().isNotEmpty()
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .alpha(if (canSubscribe) 1f else 0.5f)
                        .clip(CircleShape)
                        .background(HitoColors.Accent)
                        .clickable(enabled = canSubscribe, role = Role.Button) { subscribe() }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            subscribing -> "Subscribing…"
                            attempt == null -> "Subscribe"
                            else -> "Retry subscription"
                        },
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.OnAccent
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
        }

        val currentLoadProblem = loadProblem
        if (currentLoadProblem != null) {
            Text(
                text = currentLoadProblem,
                style = HitoTypography.small,
                color = HitoColors.Warning
            )
        }

        val currentSubscriptions = subscriptions
        if (currentSubscriptions != null) {
            if (currentSubscriptions.isEmpty()) {
                Text(
                    text = "No podcast subscriptions yet",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.Text
                )
            } else {
                Text(
                    text = "Subscribed podcasts",
                    style = HitoTypography.section,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                currentSubscriptions.forEach { subscription ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clickable(role = Role.Button) {
                                navigator.navigate(HitoRoute.PodcastDetail(subscription))
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(HitoColors.Tile),
                            contentAlignment = Alignment.Center
                        ) {
                            HitoIcon(
                                name = "podcast",
                                size = 20.dp,
                                tint = HitoColors.CoverMark
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = subscription.name,
                                style = HitoTypography.body,
                                color = HitoColors.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subscription.status ?: "Podcast",
                                style = HitoTypography.small,
                                color = if (subscription.refreshFailed) HitoColors.Warning else HitoColors.Quiet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        HitoIcon(
                            name = "chevron-right",
                            size = 16.dp,
                            tint = HitoColors.Quiet
                        )
                    }
                }
            }
        } else if (currentLoadProblem == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 60.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = HitoColors.Soft)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastScreen(
    subscription: Podcasts.Subscription,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val player = LocalHitoPlayer.current
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var current by remember(subscription.id) { mutableStateOf<Podcasts.Subscription?>(null) }
    var page by remember(subscription.id) { mutableStateOf<Podcasts.EpisodePage?>(null) }
    var more by remember(subscription.id) { mutableStateOf<List<Podcasts.Episode>>(emptyList()) }
    var next by remember(subscription.id) { mutableStateOf<String?>(null) }
    var unplayedOnly by remember(subscription.id) { mutableStateOf(true) }
    var problem by remember(subscription.id) { mutableStateOf<String?>(null) }
    var refreshing by remember(subscription.id) { mutableStateOf(false) }
    var pullRefreshing by remember(subscription.id) { mutableStateOf(false) }
    var unsubscribing by remember(subscription.id) { mutableStateOf(false) }
    var confirmingUnsubscribe by remember(subscription.id) { mutableStateOf(false) }
    var controlsMenuExpanded by remember(subscription.id) { mutableStateOf(false) }
    var menuTrack by remember(subscription.id) { mutableStateOf<Track?>(null) }

    val shown = current ?: subscription
    val episodes = (page?.episodes ?: emptyList()) + more
    val visible = if (unplayedOnly) episodes.filter { it.state != Podcasts.State.Played } else episodes

    fun play(episode: Podcasts.Episode, fromStart: Boolean) {
        val index = episodes.indexOf(episode)
        if (index < 0) return
        val start = if (fromStart || episode.state == Podcasts.State.Played) {
            0.0
        } else {
            episode.positionMs.toDouble() / 1000.0
        }
        player?.play(episodes.map { it.track }, at = index, from = shown.name, startingAt = start)
    }

    suspend fun load() {
        val currentApi = api ?: return
        val podcasts = Podcasts(api = currentApi)
        try {
            val all = podcasts.subscriptions()
            val loaded = podcasts.episodes(subscription.id, after = null)
            current = all.firstOrNull { it.id == subscription.id } ?: current
            page = loaded
            more = emptyList()
            next = loaded.next
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "Hito could not load these episodes and their saved positions. The previously shown episodes are still available."
        }
    }

    fun loadMore() {
        val currentApi = api ?: return
        val after = next ?: return
        scope.launch {
            try {
                val loaded = Podcasts(api = currentApi).episodes(subscription.id, after = after)
                more = more + loaded.episodes
                next = loaded.next
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "Hito could not load these episodes and their saved positions. The previously shown episodes are still available."
            }
        }
    }

    fun refresh() {
        val currentApi = api ?: return
        scope.launch {
            refreshing = true
            try {
                val podcasts = Podcasts(api = currentApi)
                podcasts.refresh(subscription.id, request = UUID.randomUUID().toString().lowercase())
                problem = null
                for (attemptIndex in 0 until 30) {
                    delay(2000L)
                    if (!isActive) return@launch
                    val all = try {
                        podcasts.subscriptions()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        emptyList()
                    }
                    current = all.firstOrNull { it.id == subscription.id } ?: current
                    if (current?.refreshPending == false) break
                }
                if (current?.refreshPending == true) {
                    problem = "This feed check is taking longer than expected. Check again for an update."
                }
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "Hito could not check this feed. Previously shown episodes remain available."
            } finally {
                refreshing = false
            }
        }
    }

    fun unsubscribe() {
        val currentApi = api ?: return
        scope.launch {
            unsubscribing = true
            try {
                Podcasts(api = currentApi).unsubscribe(
                    subscription.id,
                    request = UUID.randomUUID().toString().lowercase()
                )
                navigator.pop()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "Your subscription request was not confirmed."
            } finally {
                unsubscribing = false
            }
        }
    }

    LaunchedEffect(subscription.id, api) {
        load()
    }

    PullToRefreshBox(
        isRefreshing = pullRefreshing,
        onRefresh = {
            scope.launch {
                pullRefreshing = true
                try {
                    load()
                } finally {
                    pullRefreshing = false
                }
            }
        },
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Cover(
                            path = episodes.firstOrNull()?.track?.artworkPath
                                ?: listOf("api", "v1", "podcasts", subscription.id, "artwork"),
                            size = 96.dp,
                            radius = 10.dp,
                            mark = "podcast"
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Podcast",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.Soft
                            )
                            Text(
                                text = shown.name,
                                style = HitoTypography.title,
                                color = HitoColors.Text,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                            val loadedPage = page
                            if (loadedPage != null) {
                                Text(
                                    text = "${loadedPage.total} ${if (loadedPage.total == 1) "episode" else "episodes"}",
                                    style = HitoTypography.body.tnum(),
                                    color = HitoColors.Soft
                                )
                            }
                            val status = shown.status
                            if (status != null) {
                                Text(
                                    text = status,
                                    style = HitoTypography.small,
                                    color = if (shown.refreshFailed) HitoColors.Warning else HitoColors.Quiet
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val lead = page?.lead
                        val leadLabel = page?.leadLabel
                        if (lead != null && leadLabel != null) {
                            PlayAllButton(label = leadLabel) {
                                play(lead, fromStart = false)
                            }
                        }
                        Box {
                            HitoIconButton(
                                icon = "more",
                                label = "Podcast controls",
                                size = 48.dp,
                                color = HitoColors.Text,
                                onClick = { controlsMenuExpanded = true }
                            )
                            DropdownMenu(
                                expanded = controlsMenuExpanded,
                                onDismissRequest = { controlsMenuExpanded = false },
                                containerColor = HitoColors.Menu
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (refreshing) "Requesting refresh…" else "Refresh feed",
                                            color = HitoColors.Text
                                        )
                                    },
                                    enabled = !refreshing && !shown.refreshPending,
                                    onClick = {
                                        controlsMenuExpanded = false
                                        refresh()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (unsubscribing) "Unsubscribing…" else "Unsubscribe",
                                            color = HitoColors.Danger
                                        )
                                    },
                                    enabled = !unsubscribing,
                                    onClick = {
                                        controlsMenuExpanded = false
                                        confirmingUnsubscribe = true
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val currentProblem = problem
            if (currentProblem != null) {
                item {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = HitoColors.Warning,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Episodes",
                        style = HitoTypography.section,
                        color = HitoColors.Text,
                        modifier = Modifier.semantics { heading() }
                    )
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(HitoColors.Raised)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        SegmentPill(
                            title = "Unplayed",
                            selected = unplayedOnly,
                            onClick = { unplayedOnly = true }
                        )
                        SegmentPill(
                            title = "All",
                            selected = !unplayedOnly,
                            onClick = { unplayedOnly = false }
                        )
                    }
                }
            }

            if (page == null && currentProblem == null) {
                item {
                    Text(
                        text = "Loading episodes and saved positions…",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
            } else if (episodes.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "No episodes yet",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Text(
                            text = "Episodes appear here after a successful feed check.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }
            } else if (visible.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "You have played every episode on this page.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        TextAction(title = "Show all episodes") {
                            unplayedOnly = false
                        }
                    }
                }
            }

            itemsIndexed(visible, key = { _, ep -> ep.id }) { _, episode ->
                EpisodeRow(
                    episode = episode,
                    isCurrent = currentTrack?.id == episode.track.id,
                    onPlay = { fromStart -> play(episode, fromStart = fromStart) },
                    onMore = { menuTrack = episode.track }
                )
            }

            if (next != null) {
                item {
                    TextAction(title = "Load more episodes") {
                        loadMore()
                    }
                }
            }
        }
    }

    if (confirmingUnsubscribe) {
        AlertDialog(
            onDismissRequest = { confirmingUnsubscribe = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Unsubscribe from ${shown.name}?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "The podcast leaves your library. Your saved positions stay with the episodes.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingUnsubscribe = false
                        unsubscribe()
                    }
                ) {
                    Text(
                        text = "Unsubscribe",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingUnsubscribe = false }) {
                    Text(
                        text = "Cancel",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Text
                    )
                }
            }
        )
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )
}

@Composable
private fun SegmentPill(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(if (selected) HitoColors.Text else HitoColors.Raised)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = HitoTypography.smallMedium,
            color = if (selected) HitoColors.Ground else HitoColors.Soft
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(
    episode: Podcasts.Episode,
    isCurrent: Boolean,
    onPlay: (Boolean) -> Unit,
    onMore: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onPlay(false) },
                onLongClick = onMore
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = episode.track.title,
                style = HitoTypography.bodyMedium,
                color = if (isCurrent) HitoColors.Focus else HitoColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = episode.state.label,
                style = HitoTypography.small.tnum(),
                color = HitoColors.Quiet
            )
            val state = episode.state
            if (state is Podcasts.State.Remaining) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Rest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(state.fraction.toFloat().coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(HitoColors.Accent)
                    )
                }
            }
        }
        if (episode.state is Podcasts.State.Remaining) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onPlay(true) }
                    .semantics { contentDescription = "Start over ${episode.track.title}" },
                contentAlignment = Alignment.Center
            ) {
                CounterclockwiseArrowIcon()
            }
        }
        HitoIconButton(
            icon = "more-vertical",
            label = "More actions for ${episode.track.title}",
            color = HitoColors.Quiet,
            onClick = onMore
        )
    }
}

@Composable
private fun CounterclockwiseArrowIcon() {
    Canvas(modifier = Modifier.size(18.dp)) {
        val stroke = 1.8.dp.toPx()
        val inset = stroke
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        drawArc(
            color = HitoColors.Quiet,
            startAngle = -140f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        val tipX = size.width * 0.22f
        val tipY = size.height * 0.30f
        val arrow = Path().apply {
            moveTo(tipX - 3.dp.toPx(), tipY - 1.dp.toPx())
            lineTo(tipX, tipY + 3.dp.toPx())
            lineTo(tipX + 4.dp.toPx(), tipY + 1.dp.toPx())
        }
        drawPath(
            path = arrow,
            color = HitoColors.Quiet,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
