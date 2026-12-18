package app.hito.android.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hito.android.core.AppModel
import app.hito.android.core.Cover
import app.hito.android.core.LibraryRow
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.Page
import app.hito.kit.library.Album
import app.hito.kit.library.Availability
import app.hito.kit.library.Track
import app.hito.kit.library.TrackSort
import app.hito.kit.playback.Playback
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

@Stable
class FeedState<Item>(
    private val idOf: (Item) -> String
) {
    var items: List<Item> by mutableStateOf(emptyList())
        private set
    var total: Int? by mutableStateOf(null)
        private set
    var loading: Boolean by mutableStateOf(false)
        private set
    var failed: Boolean by mutableStateOf(false)
        private set
    var unsupported: String? by mutableStateOf(null)
        private set

    private var fetch: (suspend (Int) -> Page<Item>)? = null
    private var generation: Int = 0
    private var inFlight: CompletableDeferred<Unit>? = null

    val isEmpty: Boolean
        get() = total == 0 && unsupported == null

    val hasMore: Boolean
        get() = total?.let { items.size < it } ?: true

    fun replace(id: String, with: Item) {
        val index = items.indexOfFirst { idOf(it) == id }
        if (index >= 0) {
            items = items.toMutableList().also { it[index] = with }
        }
    }

    fun reset(fetch: suspend (Int) -> Page<Item>) {
        generation += 1
        inFlight?.complete(Unit)
        inFlight = null
        this.fetch = fetch
        items = emptyList()
        total = null
        failed = false
        unsupported = null
        loading = false
    }

    fun clear() {
        generation += 1
        inFlight?.complete(Unit)
        inFlight = null
        fetch = null
        items = emptyList()
        total = null
        failed = false
        unsupported = null
        loading = false
    }

    suspend fun more(model: AppModel) {
        val loader = fetch ?: return
        val existing = inFlight
        if (loading && existing != null) {
            existing.await()
            return
        }
        if (loading || !hasMore) return
        val current = generation
        val deferred = CompletableDeferred<Unit>()
        inFlight = deferred
        loading = true
        failed = false
        val offset = items.size
        try {
            val page = loader(offset)
            if (current != generation) return
            items = items + page.items
            total = page.total
        } catch (error: CancellationException) {
            throw error
        } catch (error: TrackSort.Unsupported) {
            if (current != generation) return
            unsupported = error.message
        } catch (error: Availability.Unconfirmed) {
            if (current != generation) return
            unsupported = error.message
            total = items.size
        } catch (error: Exception) {
            if (current != generation) return
            failed = true
            model.handle(error)
        } finally {
            deferred.complete(Unit)
            if (current == generation) {
                inFlight = null
                loading = false
            }
        }
    }
}

@Composable
fun <Item> FeedFooter(
    feed: FeedState<Item>,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()

    val unsupported = feed.unsupported
    if (unsupported != null) {
        Text(
            text = unsupported,
            style = HitoTypography.small,
            color = HitoColors.Soft,
            modifier = modifier.padding(vertical = 8.dp)
        )
    } else if (feed.failed) {
        Row(
            modifier = modifier.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "This didn't load.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            TextAction(title = "Try again") {
                scope.launch { feed.more(model) }
            }
        }
    } else if (feed.hasMore) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = HitoColors.Soft,
                strokeWidth = 2.5.dp
            )
        }
        LaunchedEffect(feed.items.size, feed.total, feed.hasMore, feed.failed) {
            feed.more(model)
        }
    }
}

fun Track.readied(): Track = copy(available = true)

@Composable
fun FindButton(
    track: Track,
    onFound: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var finding by remember(track.id) { mutableStateOf(false) }
    var note by remember(track.id) { mutableStateOf<String?>(null) }
    var request by remember(track.id) { mutableStateOf(UUID.randomUUID()) }

    val currentNote = note
    when {
        finding -> {
            Box(
                modifier = modifier.size(width = 52.dp, height = 44.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = HitoColors.Soft,
                    strokeWidth = 2.dp
                )
            }
        }
        currentNote != null -> {
            Text(
                text = currentNote,
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 2,
                textAlign = TextAlign.End,
                modifier = modifier
                    .width(110.dp)
                    .padding(end = 8.dp)
            )
        }
        else -> {
            Box(
                modifier = modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Find a source for ${track.title}"
                    ) {
                        val api = model.api.value ?: return@clickable
                        scope.launch {
                            finding = true
                            try {
                                when (val result = Playback(api = api).find(track.id, request = request)) {
                                    is Playback.Finding.Found -> onFound(track.readied())
                                    is Playback.Finding.NotFound -> note = result.reason
                                }
                                request = UUID.randomUUID()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                note = "Couldn't search"
                                model.handle(error)
                            } finally {
                                finding = false
                            }
                        }
                    }
                    .padding(horizontal = 14.dp)
                    .semantics { contentDescription = "Find a source for ${track.title}" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Find",
                    style = HitoTypography.smallMedium,
                    color = HitoColors.Focus
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumCard(
    album: Album,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val sizedModifier = if (width != null) {
        modifier.width(width)
    } else {
        modifier.fillMaxWidth()
    }
    Column(
        modifier = sizedModifier
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Cover(
            path = album.artworkPath,
            size = width,
            radius = 10.dp,
            modifier = if (width == null) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = album.title,
                style = HitoTypography.small,
                color = HitoColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val credit = album.credit
            if (credit != null) {
                Text(
                    text = credit,
                    style = HitoTypography.small,
                    color = HitoColors.Quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun PlayAllButton(
    label: String,
    modifier: Modifier = Modifier,
    stretch: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .then(if (stretch) Modifier.fillMaxWidth() else Modifier)
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .background(HitoColors.Accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = if (stretch) 14.dp else 22.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HitoIcon(name = "play", size = 16.dp, tint = HitoColors.OnAccent)
        Text(
            text = label,
            style = HitoTypography.bodyStrong,
            color = HitoColors.OnAccent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun OutlineButton(
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .border(1.dp, HitoColors.Line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = HitoTypography.bodyStrong,
            color = HitoColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RoundActionButton(
    icon: String,
    label: String,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .border(1.dp, HitoColors.Line, CircleShape)
            .clickable(
                enabled = !busy,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = HitoColors.Soft,
                strokeWidth = 2.dp
            )
        } else {
            HitoIcon(
                name = icon,
                size = if (icon == "play") 14.dp else 16.dp,
                tint = HitoColors.Text
            )
        }
    }
}

@Composable
fun FilterChipPill(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(CircleShape)
            .background(if (selected) HitoColors.Text else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) HitoColors.Text else HitoColors.Line,
                shape = CircleShape
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = HitoTypography.smallMedium,
            color = if (selected) HitoColors.Ground else HitoColors.Text
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryTrackRowItem(
    track: Track,
    isCurrent: Boolean,
    selectedIds: Set<String>?,
    onToggleSelect: (() -> Unit)? = null,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    onFound: (Track) -> Unit,
    modifier: Modifier = Modifier,
    showsTime: Boolean = track.isPlayable
) {
    if (selectedIds != null && onToggleSelect != null) {
        val picked = track.id in selectedIds
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (picked) HitoColors.Selected else Color.Transparent)
                .clickable(role = Role.Checkbox, onClick = onToggleSelect)
                .padding(end = 4.dp)
                .semantics { this.selected = picked },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (picked) HitoColors.Accent else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (picked) HitoColors.Accent else HitoColors.Quiet,
                            shape = RoundedCornerShape(4.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (picked) {
                        HitoIcon(
                            name = "check",
                            size = 13.dp,
                            tint = HitoColors.OnAccent
                        )
                    }
                }
            }
            LibraryRow(
                track = track,
                isCurrent = false,
                showsTime = showsTime,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(
                    onClick = onPlay,
                    onLongClick = onLongClick
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryRow(
                track = track,
                isCurrent = isCurrent,
                showsTime = showsTime,
                modifier = Modifier.weight(1f)
            )
            if (!track.isPlayable) {
                FindButton(track = track, onFound = onFound)
            }
            HitoIconButton(
                icon = "more-vertical",
                label = "More actions for ${track.title}",
                color = HitoColors.Quiet,
                onClick = onMoreClick
            )
        }
    }
}
