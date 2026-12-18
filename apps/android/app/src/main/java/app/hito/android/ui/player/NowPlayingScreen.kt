package app.hito.android.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoApi
import app.hito.android.core.LocalNavigator
import app.hito.android.core.LocalReduceMotion
import app.hito.android.core.formatDurationClock
import app.hito.android.player.HitoPlayer
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.detail.SavedCopyCard
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.gestures.PullDown
import app.hito.kit.gestures.TrackSwipe
import app.hito.kit.library.Track
import app.hito.kit.lyrics.LyricChoices
import app.hito.kit.lyrics.LyricLine
import app.hito.kit.lyrics.Lyrics
import app.hito.kit.lyrics.LyricsResult
import app.hito.kit.playback.ArtistIdentity
import app.hito.kit.playback.PlaybackSource
import app.hito.kit.playback.PlaybackSpeed
import app.hito.kit.playback.PlayerRoute
import app.hito.kit.playback.PlayerRoutes
import app.hito.kit.queue.PlayQueue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class NowPlayingPanel {
    Artwork,
    Lyrics,
    Source
}

enum class PanelChoice(val label: String) {
    Lyrics("Lyrics"),
    Next("Up next"),
    Source("Source")
}

private data class CoverSlot(
    val track: Track,
    val place: Double
)

private val LANDSCAPE_TRANSPORT_MIN_WIDTH: Dp = 280.dp
private val COVER_GAP: Dp = 32.dp

@Composable
fun NowPlayingScreen(
    player: HitoPlayer,
    routes: PlayerRoutes? = null,
    openQueue: () -> Unit,
    onGoTo: (PlayerRoute) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val api = LocalHitoApi.current
    val navigator = LocalNavigator.current
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val currentTrack by player.currentTrack.collectAsState()
    val queueState by player.queueState.collectAsState()

    var panel by remember { mutableStateOf(NowPlayingPanel.Artwork) }
    var closing by remember { mutableStateOf(false) }
    var pendingAfterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    var containerHeightPx by remember { mutableFloatStateOf(0f) }
    var coverBounds by remember { mutableStateOf(Rect.Zero) }
    var turning by remember { mutableStateOf(false) }
    var choosingArtist by remember { mutableStateOf(false) }
    var resolvedArtistGroup by remember(currentTrack?.id) { mutableStateOf<ArtistGroup?>(null) }

    val pullOffsetPx = remember { Animatable(0f) }
    val swipeOffsetPx = remember { Animatable(0f) }
    var swipeState by remember { mutableStateOf<TrackSwipe?>(null) }
    var swipeTranslationDp by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(currentTrack?.id, routes, api) {
        if (routes != null) return@LaunchedEffect
        val track = currentTrack ?: return@LaunchedEffect
        val currentApi = api ?: return@LaunchedEffect
        if (!PlayerRoutes(track).needsIdentity) return@LaunchedEffect
        resolvedArtistGroup = try {
            ArtistIdentity(currentApi).group(track)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    val effectiveRoutes = remember(routes, currentTrack, queueState.playlist, resolvedArtistGroup) {
        routes ?: currentTrack?.let { track ->
            PlayerRoutes(
                track = track,
                playlist = queueState.playlist,
                identity = resolvedArtistGroup?.takeIf { it.recordingId == track.id }
            )
        }
    }

    fun shut(then: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        pendingAfterClose = then
    }

    fun close() {
        shut(null)
    }

    fun openRoute(route: PlayerRoute) {
        shut { onGoTo(route) }
    }

    fun openTrackDetails(track: Track) {
        shut { navigator.navigate(HitoRoute.TrackDetail(track)) }
    }

    fun openArtist() {
        val artists = effectiveRoutes?.artists.orEmpty()
        if (artists.size > 1) {
            choosingArtist = true
        } else {
            artists.firstOrNull()?.let(::openRoute)
        }
    }

    BackHandler(enabled = !closing) {
        if (panel != NowPlayingPanel.Artwork) {
            panel = NowPlayingPanel.Artwork
        } else {
            close()
        }
    }

    val closeProgress by animateFloatAsState(
        targetValue = if (closing) 1f else 0f,
        animationSpec = if (reduceMotion) tween(180) else spring(stiffness = Spring.StiffnessMediumLow),
        finishedListener = { value ->
            if (closing && value >= 0.99f) {
                val next = pendingAfterClose
                pendingAfterClose = null
                onDismiss()
                next?.invoke()
            }
        },
        label = "now_playing_close"
    )

    val containerHeightDp = with(density) { containerHeightPx.toDp().value.toDouble() }
    val pullOffsetDp = with(density) { pullOffsetPx.value.toDp().value.toDouble() }
    val coverWidthDp = with(density) { coverBounds.width.toDp().value.toDouble() }

    val screenTranslationY = if (reduceMotion) {
        0f
    } else {
        (closeProgress * (containerHeightPx * 1.1f)) + pullOffsetPx.value
    }

    val screenAlpha = if (reduceMotion) {
        if (closing) {
            1f - closeProgress
        } else {
            1f - min(pullOffsetDp / max(containerHeightDp, 1.0), 0.5).toFloat()
        }
    } else {
        1f
    }

    fun springPullBack() {
        scope.launch {
            if (reduceMotion) {
                pullOffsetPx.snapTo(0f)
            } else {
                pullOffsetPx.animateTo(
                    0f,
                    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                )
            }
        }
    }

    fun springSwipeBack() {
        scope.launch {
            if (reduceMotion) {
                swipeOffsetPx.snapTo(0f)
            } else {
                swipeOffsetPx.animateTo(
                    0f,
                    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                )
            }
            swipeTranslationDp = 0f
            swipeState = null
        }
    }

    fun finishSwipe(ended: TrackSwipe, velocityXdp: Double) {
        val turn = ended.turn(velocity = velocityXdp, width = coverWidthDp)
        if (turn == null) {
            springSwipeBack()
            return
        }
        if (!ended.slides || reduceMotion) {
            when (turn) {
                TrackSwipe.Turn.NEXT -> player.next()
                TrackSwipe.Turn.PREVIOUS -> player.previous()
            }
            springSwipeBack()
            return
        }
        turning = true
        val gapPx = with(density) { COVER_GAP.toPx() }
        val landingPx = (coverBounds.width + gapPx) * if (turn == TrackSwipe.Turn.NEXT) -1f else 1f
        scope.launch {
            swipeOffsetPx.animateTo(
                landingPx,
                spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)
            )
            when (turn) {
                TrackSwipe.Turn.NEXT -> player.next()
                TrackSwipe.Turn.PREVIOUS -> player.previous()
            }
            swipeOffsetPx.snapTo(0f)
            swipeTranslationDp = 0f
            swipeState = null
            turning = false
        }
    }

    fun pullModifier(allowHorizontalCoverSwipe: Boolean): Modifier = Modifier.pointerInput(
        panel,
        closing,
        turning,
        allowHorizontalCoverSwipe,
        queueState.hasNext,
        queueState.played.size
    ) {
        var pull = PullDown()
        var totalX = 0f
        var totalY = 0f
        var startedInCover = false
        var activeSwipe: TrackSwipe? = null
        val velocityTracker = VelocityTracker()

        detectDragGestures(
            onDragStart = { startOffset ->
                pull = PullDown()
                totalX = 0f
                totalY = 0f
                activeSwipe = null
                velocityTracker.resetTracking()
                startedInCover = allowHorizontalCoverSwipe && panel == NowPlayingPanel.Artwork
                if (!startedInCover) {
                    startedInCover = false
                }
            },
            onDragEnd = {
                if (closing || turning) return@detectDragGestures
                val velocity = velocityTracker.calculateVelocity()
                val vxDp = (velocity.x / density.density).toDouble()
                val vyDp = (velocity.y / density.density).toDouble()
                val currentSwipe = activeSwipe
                if (currentSwipe != null) {
                    activeSwipe = null
                    finishSwipe(currentSwipe, velocityXdp = vxDp)
                } else if (pull.closes(velocity = vyDp, height = max(containerHeightDp, 1.0))) {
                    close()
                } else {
                    springPullBack()
                }
            },
            onDragCancel = {
                if (activeSwipe != null) {
                    activeSwipe = null
                    springSwipeBack()
                } else {
                    springPullBack()
                }
            },
            onDrag = { change, dragAmount ->
                if (closing || turning) return@detectDragGestures
                change.consume()
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                totalX += dragAmount.x
                totalY += dragAmount.y
                val xDp = (totalX / density.density).toDouble()
                val yDp = (totalY / density.density).toDouble()
                pull.drag(x = xDp, y = yDp)
                if (pull.axis == PullDown.Axis.HORIZONTAL && startedInCover) {
                    if (activeSwipe == null) {
                        val hasPrevious = queueState.played.isNotEmpty() || player.positionSec.value > 0.0
                        val created = TrackSwipe(
                            hasNext = queueState.hasNext,
                            hasPrevious = hasPrevious && player.positionSec.value <= PlayQueue.RESTARTS_AFTER
                        )
                        activeSwipe = created
                        swipeState = created
                    }
                    activeSwipe?.drag(x = xDp)
                    val swipeOffset = activeSwipe?.offset ?: 0.0
                    swipeTranslationDp = activeSwipe?.translation?.toFloat() ?: 0f
                    scope.launch {
                        swipeOffsetPx.snapTo((swipeOffset * density.density).toFloat())
                    }
                } else if (pull.axis == PullDown.Axis.VERTICAL) {
                    val verticalPx = (pull.offset * density.density).toFloat()
                    scope.launch {
                        pullOffsetPx.snapTo(verticalPx)
                    }
                }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerHeightPx = it.height.toFloat() }
            .graphicsLayer {
                translationY = screenTranslationY
                alpha = screenAlpha
            }
            .background(HitoColors.Stage)
            .systemBarsPadding()
    ) {
        val track = currentTrack
        if (track == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(pullModifier(allowHorizontalCoverSwipe = false))
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                HitoIconButton(
                    icon = "chevron-down",
                    label = "Close now playing",
                    glyph = 22.dp,
                    onClick = { close() },
                    modifier = Modifier.align(Alignment.TopStart)
                )
                Text(
                    text = "Nothing is playing.",
                    style = HitoTypography.body,
                    color = HitoColors.Soft,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isLandscape = maxWidth > maxHeight
                if (panel == NowPlayingPanel.Artwork) {
                    if (isLandscape) {
                        val coverSize = max(120f, min(maxHeight.value - 24f, maxWidth.value * 0.39f)).dp
                        val availableWidth = maxWidth - 40.dp
                        val showsArtwork = availableWidth >= coverSize + 24.dp + LANDSCAPE_TRANSPORT_MIN_WIDTH
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (showsArtwork) {
                                CoverCarousel(
                                    track = track,
                                    queueState = queueState,
                                    swipe = swipeState,
                                    swipeOffsetPx = swipeOffsetPx.value,
                                    swipeTranslationDp = swipeTranslationDp,
                                    reduceMotion = reduceMotion,
                                    onCoverBounds = { coverBounds = it },
                                    modifier = Modifier
                                        .size(coverSize)
                                        .then(pullModifier(allowHorizontalCoverSwipe = true))
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PlayerHeader(
                                    player = player,
                                    track = track,
                                    routes = effectiveRoutes,
                                    onClose = { close() },
                                    onOpenQueue = openQueue,
                                    onGoTo = ::openRoute,
                                    onOpenDetails = { openTrackDetails(track) },
                                    modifier = pullModifier(allowHorizontalCoverSwipe = false)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f, fill = true)
                                        .verticalScroll(rememberScrollState()),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    TrackDetailsBlock(
                                        player = player,
                                        track = track,
                                        routes = effectiveRoutes,
                                        contextFirst = false,
                                        onOpenRoute = ::openRoute,
                                        onOpenArtist = ::openArtist
                                    )
                                }
                                ArtworkTimeline(player = player)
                                TransportRow(
                                    player = player,
                                    hasNext = queueState.hasNext,
                                    modifier = Modifier.widthIn(min = LANDSCAPE_TRANSPORT_MIN_WIDTH)
                                )
                                PanelPicker(
                                    selection = NowPlayingPanel.Artwork,
                                    onPick = { choice ->
                                        when (choice) {
                                            PanelChoice.Lyrics -> panel = NowPlayingPanel.Lyrics
                                            PanelChoice.Next -> openQueue()
                                            PanelChoice.Source -> panel = NowPlayingPanel.Source
                                        }
                                    }
                                )
                            }
                        }
                    } else {
                        val detailsMaxHeight = min(maxHeight.value * 0.25f, 170f).dp
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp)
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            PlayerHeader(
                                player = player,
                                track = track,
                                routes = effectiveRoutes,
                                onClose = { close() },
                                onOpenQueue = openQueue,
                                onGoTo = ::openRoute,
                                onOpenDetails = { openTrackDetails(track) },
                                modifier = pullModifier(allowHorizontalCoverSwipe = false)
                            )
                            CoverCarousel(
                                track = track,
                                queueState = queueState,
                                swipe = swipeState,
                                swipeOffsetPx = swipeOffsetPx.value,
                                swipeTranslationDp = swipeTranslationDp,
                                reduceMotion = reduceMotion,
                                onCoverBounds = { coverBounds = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .then(pullModifier(allowHorizontalCoverSwipe = true))
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = detailsMaxHeight)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                TrackDetailsBlock(
                                    player = player,
                                    track = track,
                                    routes = effectiveRoutes,
                                    contextFirst = true,
                                    onOpenRoute = ::openRoute,
                                    onOpenArtist = ::openArtist
                                )
                            }
                            ArtworkTimeline(player = player)
                            TransportRow(
                                player = player,
                                hasNext = queueState.hasNext
                            )
                            PanelPicker(
                                selection = NowPlayingPanel.Artwork,
                                onPick = { choice ->
                                    when (choice) {
                                        PanelChoice.Lyrics -> panel = NowPlayingPanel.Lyrics
                                        PanelChoice.Next -> openQueue()
                                        PanelChoice.Source -> panel = NowPlayingPanel.Source
                                    }
                                }
                            )
                        }
                    }
                } else {
                    PanelsView(
                        player = player,
                        track = track,
                        panel = panel,
                        onBackToArtwork = { panel = NowPlayingPanel.Artwork },
                        onSelectPanel = { choice ->
                            when (choice) {
                                PanelChoice.Lyrics -> panel = NowPlayingPanel.Lyrics
                                PanelChoice.Next -> openQueue()
                                PanelChoice.Source -> panel = NowPlayingPanel.Source
                            }
                        },
                        headerDragModifier = pullModifier(allowHorizontalCoverSwipe = false)
                    )
                }
            }
        }
    }

    if (choosingArtist) {
        val artists = effectiveRoutes?.artists.orEmpty()
        AlertDialog(
            onDismissRequest = { choosingArtist = false },
            containerColor = HitoColors.Menu,
            titleContentColor = HitoColors.Text,
            title = {
                Text(
                    text = "Go to artist",
                    style = HitoTypography.heading
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    artists.forEach { route ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) {
                                    choosingArtist = false
                                    openRoute(route)
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = route.title,
                                style = HitoTypography.body,
                                color = HitoColors.Text
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingArtist = false }) {
                    Text(
                        text = "Cancel",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Focus
                    )
                }
            }
        )
    }
}

@Composable
private fun PlayerHeader(
    player: HitoPlayer,
    track: Track,
    routes: PlayerRoutes?,
    onClose: () -> Unit,
    onOpenQueue: () -> Unit,
    onGoTo: (PlayerRoute) -> Unit,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val speed by player.speed.collectAsState()
    var speedMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var artistSubmenuOpen by remember { mutableStateOf(false) }
    val likedIds by player.likedIds.collectAsState()
    val unlikedIds by player.unlikedIds.collectAsState()
    val isLiked = likedIds.contains(track.id) || (track.liked && !unlikedIds.contains(track.id))

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HitoIconButton(
            icon = "chevron-down",
            label = "Close now playing",
            size = 44.dp,
            glyph = 22.dp,
            onClick = onClose
        )
        Spacer(modifier = Modifier.weight(1f))
        Box {
            val speedLabel = PlaybackSpeed.label(speed)
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Playback speed",
                        onClick = { speedMenuOpen = true }
                    )
                    .padding(horizontal = 8.dp)
                    .semantics {
                        contentDescription = "Playback speed"
                        stateDescription = speedLabel
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = speedLabel,
                    style = HitoTypography.smallStrong.tnum(),
                    color = if (speed == 1.0) HitoColors.Soft else HitoColors.Focus
                )
            }
            DropdownMenu(
                expanded = speedMenuOpen,
                onDismissRequest = { speedMenuOpen = false },
                containerColor = HitoColors.Menu
            ) {
                PlaybackSpeed.choices.forEach { choice ->
                    val chosen = choice == speed
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = PlaybackSpeed.label(choice),
                                style = if (chosen) HitoTypography.bodyBold.tnum() else HitoTypography.body.tnum(),
                                color = if (chosen) HitoColors.Focus else HitoColors.Text
                            )
                        },
                        trailingIcon = if (chosen) {
                            { HitoIcon(name = "check", size = 16.dp, tint = HitoColors.Focus) }
                        } else {
                            null
                        },
                        onClick = {
                            speedMenuOpen = false
                            player.setSpeed(choice)
                        }
                    )
                }
            }
        }

        Box {
            HitoIconButton(
                icon = "more",
                label = "More actions",
                size = 44.dp,
                glyph = 20.dp,
                onClick = { moreMenuOpen = true }
            )
            DropdownMenu(
                expanded = moreMenuOpen,
                onDismissRequest = { moreMenuOpen = false },
                containerColor = HitoColors.Menu
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isLiked) "Remove from Liked tracks" else "Like",
                            style = HitoTypography.body,
                            color = HitoColors.Text
                        )
                    },
                    onClick = {
                        moreMenuOpen = false
                        player.toggleLike(track)
                    }
                )
                GoToMenuItems(
                    routes = routes,
                    onPickArtistMenu = {
                        moreMenuOpen = false
                        artistSubmenuOpen = true
                    },
                    onGoTo = { route ->
                        moreMenuOpen = false
                        onGoTo(route)
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Up next",
                            style = HitoTypography.body,
                            color = HitoColors.Text
                        )
                    },
                    onClick = {
                        moreMenuOpen = false
                        onOpenQueue()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Track details",
                            style = HitoTypography.body,
                            color = HitoColors.Text
                        )
                    },
                    onClick = {
                        moreMenuOpen = false
                        onOpenDetails()
                    }
                )
            }
            DropdownMenu(
                expanded = artistSubmenuOpen,
                onDismissRequest = { artistSubmenuOpen = false },
                containerColor = HitoColors.Menu
            ) {
                routes?.artists.orEmpty().forEach { artistRoute ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = artistRoute.title,
                                style = HitoTypography.body,
                                color = HitoColors.Text
                            )
                        },
                        colors = MenuDefaults.itemColors(textColor = HitoColors.Text),
                        onClick = {
                            artistSubmenuOpen = false
                            onGoTo(artistRoute)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverCarousel(
    track: Track,
    queueState: app.hito.android.player.QueueSnapshot,
    swipe: TrackSwipe?,
    swipeOffsetPx: Float,
    swipeTranslationDp: Float,
    reduceMotion: Boolean,
    onCoverBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val slots = remember(track.id, swipe, queueState.played.lastOrNull()?.id, queueState.following?.id, reduceMotion) {
        val list = mutableListOf(CoverSlot(track = track, place = 0.0))
        if (swipe != null && !reduceMotion) {
            val previous = queueState.played.lastOrNull()
            if (swipe.hasPrevious && previous != null && previous.id != track.id) {
                list.add(0, CoverSlot(track = previous, place = -1.0))
            }
            val next = queueState.following
            if (swipe.hasNext && next != null && next.id != track.id && list.none { it.track.id == next.id }) {
                list.add(CoverSlot(track = next, place = 1.0))
            }
        }
        list
    }

    var boxWidthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val gapPx = with(density) { COVER_GAP.toPx() }
    val reducedOpacity = if (reduceMotion && boxWidthPx > 0f) {
        val translationPx = abs(swipeTranslationDp) * density.density
        1f - min(translationPx / max(boxWidthPx, 1f), 0.5f)
    } else {
        1f
    }

    BoxWithConstraints(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                boxWidthPx = coordinates.size.width.toFloat()
                onCoverBounds(coordinates.boundsInRoot())
            }
            .graphicsLayer {
                translationX = if (reduceMotion) 0f else swipeOffsetPx
                alpha = reducedOpacity
            },
        contentAlignment = Alignment.Center
    ) {
        val coverSize = minOf(maxWidth, maxHeight)
        slots.forEach { slot ->
            val offsetX = (slot.place * (boxWidthPx + gapPx)).roundToInt()
            Box(
                modifier = Modifier
                    .size(coverSize)
                    .offset { IntOffset(offsetX, 0) }
                    .shadow(elevation = 24.dp, shape = RoundedCornerShape(16.dp))
            ) {
                Cover(
                    path = slot.track.artworkPath,
                    size = coverSize,
                    radius = 16.dp
                )
            }
        }
    }
}

@Composable
private fun TrackDetailsBlock(
    player: HitoPlayer,
    track: Track,
    routes: PlayerRoutes?,
    contextFirst: Boolean,
    onOpenRoute: (PlayerRoute) -> Unit,
    onOpenArtist: () -> Unit
) {
    val state by player.state.collectAsState()
    val buffering by player.buffering.collectAsState()
    val retrying by player.retrying.collectAsState()
    val notice by player.notice.collectAsState()
    val sourceLabel by player.sourceLabel.collectAsState()
    val queueState by player.queueState.collectAsState()

    val statusText = when {
        retrying != null -> HitoPlayer.searchingText(retrying)
        buffering -> "Buffering…"
        notice != null -> notice ?: "Ready"
        state == HitoPlayer.State.Loading -> HitoPlayer.searchingText(null)
        sourceLabel != null -> "Ready · from $sourceLabel"
        else -> "Ready"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (contextFirst) {
                PlayingFromLine(
                    context = queueState.context,
                    route = routes?.playingFrom,
                    onOpenRoute = onOpenRoute
                )
            }

            val albumRoute = routes?.album
            Text(
                text = track.title,
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = if (albumRoute != null) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = "Opens the album",
                        onClick = { onOpenRoute(albumRoute) }
                    )
                } else {
                    Modifier
                }
            )

            val hasArtists = routes?.artists?.isNotEmpty() == true
            val artistHint = if ((routes?.artists?.size ?: 0) > 1) {
                "Chooses an artist to open"
            } else {
                "Opens the artist"
            }
            Text(
                text = track.artist,
                style = HitoTypography.body,
                color = HitoColors.Soft,
                modifier = if (hasArtists) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = artistHint,
                        onClick = onOpenArtist
                    )
                } else {
                    Modifier
                }
            )

            if (!contextFirst) {
                PlayingFromLine(
                    context = queueState.context,
                    route = routes?.playingFrom,
                    onOpenRoute = onOpenRoute
                )
            }

            Row(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (notice == null) HitoColors.Text else HitoColors.Warning)
                )
                Text(
                    text = statusText,
                    style = HitoTypography.small,
                    color = if (notice == null) HitoColors.Soft else HitoColors.Warning,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        LikeButton(player = player, track = track)
    }
}

@Composable
private fun PlayingFromLine(
    context: String?,
    route: PlayerRoute?,
    onOpenRoute: (PlayerRoute) -> Unit
) {
    val label = context ?: return
    val hint = when (route) {
        is PlayerRoute.PlaylistRoute -> "Opens the playlist"
        is PlayerRoute.AlbumRoute -> "Opens the album"
        is PlayerRoute.ArtistRoute, is PlayerRoute.ArtistGroupRoute -> "Opens the artist"
        null -> null
    }
    Text(
        text = "Playing from $label",
        style = HitoTypography.label,
        color = HitoColors.Soft,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = if (route != null && hint != null) {
            Modifier.clickable(
                role = Role.Button,
                onClickLabel = hint,
                onClick = { onOpenRoute(route) }
            )
        } else {
            Modifier
        }
    )
}

@Composable
private fun LikeButton(
    player: HitoPlayer,
    track: Track
) {
    val likedIds by player.likedIds.collectAsState()
    val unlikedIds by player.unlikedIds.collectAsState()
    val liked = likedIds.contains(track.id) || (track.liked && !unlikedIds.contains(track.id))

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Like",
                onClick = { player.toggleLike(track) }
            )
            .semantics {
                contentDescription = "Like"
                selected = liked
            },
        contentAlignment = Alignment.Center
    ) {
        HitoIcon(
            name = if (liked) "heart-filled" else "heart",
            size = 24.dp,
            tint = if (liked) HitoColors.Liked else HitoColors.Soft
        )
    }
}

@Composable
private fun ArtworkTimeline(player: HitoPlayer) {
    val position by player.positionSec.collectAsState()
    val duration by player.durationSec.collectAsState()
    var draggingSec by remember { mutableStateOf<Double?>(null) }
    val displayPos = draggingSec ?: position
    val remaining = max(duration - displayPos, 0.0)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SeekBar(
            positionSec = displayPos,
            durationSec = duration,
            onDrag = { draggingSec = it },
            onCommit = { committed ->
                draggingSec = null
                player.seek(committed)
            },
            onCancel = { draggingSec = null }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {},
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDurationClock(displayPos),
                style = HitoTypography.caption.tnum(),
                color = HitoColors.Soft
            )
            Text(
                text = "-${formatDurationClock(remaining)}",
                style = HitoTypography.caption.tnum(),
                color = HitoColors.Soft
            )
        }
    }
}

@Composable
private fun PanelTimeline(player: HitoPlayer) {
    val position by player.positionSec.collectAsState()
    val duration by player.durationSec.collectAsState()
    var draggingSec by remember { mutableStateOf<Double?>(null) }
    val displayPos = draggingSec ?: position

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = formatDurationClock(displayPos),
            style = HitoTypography.caption.tnum(),
            color = HitoColors.Soft,
            modifier = Modifier.clearAndSetSemantics {}
        )
        SeekBar(
            positionSec = displayPos,
            durationSec = duration,
            onDrag = { draggingSec = it },
            onCommit = { committed ->
                draggingSec = null
                player.seek(committed)
            },
            onCancel = { draggingSec = null },
            modifier = Modifier.weight(1f)
        )
        Text(
            text = formatDurationClock(duration),
            style = HitoTypography.caption.tnum(),
            color = HitoColors.Soft,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

@Composable
private fun SeekBar(
    positionSec: Double,
    durationSec: Double,
    onDrag: (Double) -> Unit,
    onCommit: (Double) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val total = max(durationSec, 1.0)
    val clamped = min(max(positionSec, 0.0), total)
    val fraction = (clamped / total).toFloat()
    var widthPx by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .onSizeChanged { widthPx = max(it.width.toFloat(), 1f) }
            .pointerInput(total) {
                detectTapGestures { offset ->
                    val target = (offset.x / widthPx).coerceIn(0f, 1f) * total
                    onCommit(target)
                }
            }
            .pointerInput(total) {
                var currentX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        currentX = start.x
                        val target = (currentX / widthPx).coerceIn(0f, 1f) * total
                        onDrag(target)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        currentX = (currentX + dragAmount).coerceIn(0f, widthPx)
                        val target = (currentX / widthPx).coerceIn(0f, 1f) * total
                        onDrag(target)
                    },
                    onDragEnd = {
                        val target = (currentX / widthPx).coerceIn(0f, 1f) * total
                        onCommit(target)
                    },
                    onDragCancel = onCancel
                )
            }
            .semantics {
                contentDescription = "Seek"
                stateDescription = "${formatDurationClock(clamped)} of ${formatDurationClock(durationSec)}"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = clamped.toFloat(),
                    range = 0f..total.toFloat()
                )
                setProgress { target ->
                    onCommit(target.toDouble().coerceIn(0.0, durationSec.coerceAtLeast(0.0)))
                    true
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(HitoColors.Rest)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(CircleShape)
                .background(HitoColors.Text)
        )
        val thumbSizePx = with(density) { 12.dp.toPx() }
        val thumbOffsetX = (widthPx * fraction - thumbSizePx / 2f)
            .coerceIn(0f, max(widthPx - thumbSizePx, 0f))
            .roundToInt()
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffsetX, 0) }
                .size(12.dp)
                .clip(CircleShape)
                .background(HitoColors.Text)
        )
    }
}

@Composable
private fun TransportRow(
    player: HitoPlayer,
    hasNext: Boolean,
    modifier: Modifier = Modifier
) {
    val queueState by player.queueState.collectAsState()
    val shuffled = queueState.shuffled
    val repeatMode = queueState.repeatMode

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Shuffle",
                    onClick = { player.toggleShuffle() }
                )
                .semantics {
                    contentDescription = "Shuffle"
                    selected = shuffled
                },
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(
                name = "shuffle",
                size = 20.dp,
                tint = if (shuffled) HitoColors.Focus else HitoColors.Soft
            )
        }

        PlayerIconButton(
            icon = "previous",
            label = "Previous track",
            size = 56.dp,
            glyph = 26.dp,
            onClick = { player.previous() }
        )

        PlayButton(
            player = player,
            size = 72.dp,
            light = true,
            glyph = 26.dp
        )

        PlayerIconButton(
            icon = "next",
            label = "Next track",
            size = 56.dp,
            glyph = 26.dp,
            enabled = hasNext,
            onClick = { player.next() }
        )

        RepeatButton(
            repeatMode = repeatMode,
            onClick = { player.cycleRepeat() }
        )
    }
}

@Composable
private fun RepeatButton(
    repeatMode: PlayQueue.RepeatMode,
    onClick: () -> Unit
) {
    val tint = if (repeatMode == PlayQueue.RepeatMode.OFF) HitoColors.Soft else HitoColors.Focus
    val description = when (repeatMode) {
        PlayQueue.RepeatMode.OFF -> "Off"
        PlayQueue.RepeatMode.LIST -> "All"
        PlayQueue.RepeatMode.TRACK -> "This track"
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Repeat",
                onClick = onClick
            )
            .semantics {
                contentDescription = "Repeat"
                stateDescription = description
            },
        contentAlignment = Alignment.Center
    ) {
        Box {
            HitoIcon(
                name = "repeat",
                size = 20.dp,
                tint = tint
            )
            if (repeatMode == PlayQueue.RepeatMode.TRACK) {
                Text(
                    text = "1",
                    style = HitoTypography.tabCurrent,
                    color = tint,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-6).dp)
                )
            }
        }
    }
}

@Composable
private fun PanelPicker(
    selection: NowPlayingPanel,
    onPick: (PanelChoice) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(HitoColors.Text.copy(alpha = 0.1f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PanelChoice.entries.forEach { choice ->
            val isSelected = (choice == PanelChoice.Lyrics && selection == NowPlayingPanel.Lyrics) ||
                (choice == PanelChoice.Source && selection == NowPlayingPanel.Source)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(CircleShape)
                    .then(
                        if (isSelected) {
                            Modifier.background(HitoColors.Text)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(role = Role.Tab, onClick = { onPick(choice) })
                    .semantics { selected = isSelected },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = choice.label,
                    style = HitoTypography.bodyMedium,
                    color = if (isSelected) HitoColors.Stage else HitoColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PanelsView(
    player: HitoPlayer,
    track: Track,
    panel: NowPlayingPanel,
    onBackToArtwork: () -> Unit,
    onSelectPanel: (PanelChoice) -> Unit,
    headerDragModifier: Modifier
) {
    val state by player.state.collectAsState()
    val buffering by player.buffering.collectAsState()
    val retrying by player.retrying.collectAsState()
    val notice by player.notice.collectAsState()
    val sourceLabel by player.sourceLabel.collectAsState()
    val subtitle = HitoPlayer.subtitleText(
        state = state,
        buffering = buffering,
        retrying = retrying,
        notice = notice,
        current = track,
        sourceLabel = sourceLabel
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(headerDragModifier),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HitoIconButton(
                icon = "chevron-down",
                label = "Close panel, back to artwork",
                glyph = 22.dp,
                onClick = onBackToArtwork
            )
            Cover(path = track.artworkPath, size = 48.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    style = HitoTypography.bodyBold,
                    color = HitoColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = HitoTypography.small,
                    color = if (notice == null) HitoColors.Soft else HitoColors.Warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            PlayButton(
                player = player,
                size = 48.dp,
                light = true
            )
        }

        PanelTimeline(player = player)

        PanelPicker(
            selection = panel,
            onPick = onSelectPanel
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (panel) {
                NowPlayingPanel.Lyrics -> LyricsPanel(player = player, track = track)
                NowPlayingPanel.Source -> SourcePanel(player = player, track = track)
                NowPlayingPanel.Artwork -> Unit
            }
        }
    }
}

@Composable
private fun LyricsPanel(
    player: HitoPlayer,
    track: Track
) {
    val model = LocalAppModel.current
    val api = LocalHitoApi.current
    val reduceMotion = LocalReduceMotion.current

    var result by remember(track.id) { mutableStateOf<LyricsResult?>(null) }
    var failed by remember(track.id) { mutableStateOf(false) }
    var failure by remember(track.id) { mutableStateOf("Lyrics didn't load.") }
    var reloadNonce by remember(track.id) { mutableIntStateOf(0) }
    var changing by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id, api, reloadNonce) {
        val currentApi = api ?: return@LaunchedEffect
        result = null
        failed = false
        try {
            result = try {
                LyricChoices(currentApi).best(
                    track.id,
                    automatic = LyricChoices.automaticEnabled(player.store, player.account)
                )
            } catch (error: HitoAPI.Problem.Refused) {
                if (error.status == 404) {
                    Lyrics(currentApi).load(track.id)
                } else {
                    throw error
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failure = PluginTrouble.message(error, otherwise = "Lyrics didn't load.")
            failed = true
            model.handle(error)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (val loaded = result) {
            is LyricsResult.Lines -> {
                val synced = remember(loaded.lines) { loaded.lines.any { it.start >= 0.0 } }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (synced) {
                        SyncedLyricsList(
                            player = player,
                            lines = loaded.lines,
                            reduceMotion = reduceMotion
                        )
                    } else {
                        PlainLyricsList(lines = loaded.lines)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "from ${loaded.from}",
                        style = HitoTypography.caption,
                        color = HitoColors.Soft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextAction(
                        title = "Change lyrics",
                        onClick = { changing = true }
                    )
                }
            }
            LyricsResult.None -> {
                Spacer(modifier = Modifier.weight(1f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "No lyrics for this track",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text
                    )
                    Text(
                        text = "Lyrics come from a plugin that offers them. None of your plugins has these.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                    TextAction(
                        title = "Find lyrics",
                        onClick = { changing = true }
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }
            null -> {
                Spacer(modifier = Modifier.weight(1f))
                if (failed) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = failure,
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                        TextAction(
                            title = "Try again",
                            onClick = { reloadNonce += 1 }
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = HitoColors.Soft,
                            strokeWidth = 2.dp
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    if (changing) {
        LyricsSheet(
            track = track,
            onChanged = { reloadNonce += 1 },
            onDismiss = { changing = false }
        )
    }
}

@Composable
private fun SyncedLyricsList(
    player: HitoPlayer,
    lines: List<LyricLine>,
    reduceMotion: Boolean
) {
    val position by player.positionSec.collectAsState()
    val current = remember(lines, position) {
        val index = lines.indexOfLast { it.start <= position }
        if (index >= 0) index else 0
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var following by remember { mutableStateOf(true) }
    val userScrollDetector = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    following = false
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(current, following) {
        if (!following) return@LaunchedEffect
        val layoutInfo = listState.layoutInfo
        val viewportHeight = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
        val centerOffset = -(viewportHeight / 3)
        if (reduceMotion) {
            listState.scrollToItem(current, scrollOffset = centerOffset)
        } else {
            listState.animateScrollToItem(current, scrollOffset = centerOffset)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(userScrollDetector)
        ) {
            itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
                val isCurrent = index == current
                val isPast = index < current
                Text(
                    text = line.text,
                    style = if (isCurrent) HitoTypography.lyricCurrent else HitoTypography.lyric,
                    color = when {
                        isCurrent -> HitoColors.Text
                        isPast -> HitoColors.Quiet
                        else -> HitoColors.Soft
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) {
                            player.seek(line.start)
                            following = true
                        }
                        .padding(vertical = 2.dp)
                )
            }
        }

        if (!following) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .shadow(elevation = 12.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(HitoColors.Text)
                    .defaultMinSize(minHeight = 44.dp)
                    .clickable(role = Role.Button) {
                        following = true
                        scope.launch {
                            val viewportHeight = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
                            val centerOffset = -(viewportHeight / 3)
                            if (reduceMotion) {
                                listState.scrollToItem(current, scrollOffset = centerOffset)
                            } else {
                                listState.animateScrollToItem(current, scrollOffset = centerOffset)
                            }
                        }
                    }
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HitoIcon(
                    name = "arrow-up",
                    size = 14.dp,
                    tint = HitoColors.Stage
                )
                Text(
                    text = "Back to current line",
                    style = HitoTypography.smallMedium,
                    color = HitoColors.Stage
                )
            }
        }
    }
}

@Composable
private fun PlainLyricsList(lines: List<LyricLine>) {
    LazyColumn(
        contentPadding = PaddingValues(vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(lines, key = { index, _ -> index }) { _, line ->
            Text(
                text = line.text,
                style = HitoTypography.lyric,
                color = HitoColors.Soft,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SourcePanel(
    player: HitoPlayer,
    track: Track
) {
    val model = LocalAppModel.current
    val sourceId by player.sourceId.collectAsState()
    val pickedSource by player.pickedSource.collectAsState()

    var sources by remember(track.id) { mutableStateOf<List<PlaybackSource>?>(null) }
    var failed by remember(track.id) { mutableStateOf(false) }
    var reloadNonce by remember(track.id) { mutableIntStateOf(0) }

    LaunchedEffect(track.id, sourceId, reloadNonce) {
        failed = false
        try {
            sources = player.sources()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val loadedSources = sources
        val current = loadedSources?.firstOrNull { it.id == sourceId }
        if (current != null) {
            Text(
                text = "Playing from",
                style = HitoTypography.label,
                color = HitoColors.Soft,
                modifier = Modifier.padding(top = 4.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HitoColors.Text.copy(alpha = 0.1f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Text)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = current.label,
                        style = HitoTypography.bodyBold,
                        color = HitoColors.Text
                    )
                    Text(
                        text = if (pickedSource) "Ready · you picked it" else "Ready · picked automatically",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
                if (pickedSource) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(CircleShape)
                            .border(1.dp, HitoColors.Text.copy(alpha = 0.4f), CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Go back to the automatic source",
                                onClick = { player.useAutomaticSource() }
                            )
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Automatic",
                            style = HitoTypography.smallMedium,
                            color = HitoColors.Text
                        )
                    }
                } else {
                    Text(
                        text = "Current",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Soft
                    )
                }
            }
        }

        val others = loadedSources.orEmpty().filter { it.id != sourceId }
        val copyable = loadedSources?.any { it.provider != "local" } == true
        if (others.isNotEmpty() || copyable) {
            Text(
                text = "Other sources for this track",
                style = HitoTypography.label,
                color = HitoColors.Soft,
                modifier = Modifier.padding(top = 6.dp)
            )
            if (copyable) {
                SavedCopyCard(
                    track = track,
                    containerColor = HitoColors.Text.copy(alpha = 0.06f)
                )
            }
            others.forEach { source ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(HitoColors.Text.copy(alpha = 0.06f))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (source.ready) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(HitoColors.Text)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .border(1.5.dp, HitoColors.Warning, CircleShape)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = source.label,
                            style = HitoTypography.bodyBold,
                            color = HitoColors.Text
                        )
                        Text(
                            text = sourceNote(source),
                            style = HitoTypography.small,
                            color = if (source.ready) HitoColors.Soft else HitoColors.Warning
                        )
                    }
                    if (source.ready) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .background(HitoColors.Text)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "Use ${source.label}",
                                    onClick = { player.playSource(source.id) }
                                )
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Use",
                                style = HitoTypography.smallMedium,
                                color = HitoColors.Stage
                            )
                        }
                    }
                }
            }
        }

        if (loadedSources == null) {
            if (failed) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sources didn't load.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                    TextAction(
                        title = "Try again",
                        onClick = { reloadNonce += 1 }
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp),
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

private fun sourceNote(source: PlaybackSource): String = when {
    source.missingFile -> "No file in your music folders"
    !source.ready -> "Not ready yet"
    source.bestGuess -> "Ready · best guess"
    else -> "Ready"
}
