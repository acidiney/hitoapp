package app.hito.android.ui.root

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.HitoLogger
import app.hito.android.core.HitoNavigator
import app.hito.android.core.HitoRoute
import app.hito.android.core.HitoTab
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoApi
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.core.LocalReduceMotion
import app.hito.android.core.SettingsPage
import app.hito.android.core.toHitoRoute
import app.hito.android.ui.browse.DiscoverScreen
import app.hito.android.ui.browse.GenreScreen
import app.hito.android.ui.browse.HomeScreen
import app.hito.android.ui.browse.LibraryScreen
import app.hito.android.ui.browse.SearchScreen
import app.hito.android.ui.browse.TrackListScreen
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.detail.AlbumScreen
import app.hito.android.ui.detail.ArtistGroupScreen
import app.hito.android.ui.detail.ArtistScreen
import app.hito.android.ui.detail.ArtistSheet
import app.hito.android.ui.detail.AudiobookScreen
import app.hito.android.ui.detail.CatalogAlbumScreen
import app.hito.android.ui.detail.PlaylistScreen
import app.hito.android.ui.detail.PodcastScreen
import app.hito.android.ui.detail.TrackScreen
import app.hito.android.ui.player.MiniPlayer
import app.hito.android.ui.player.NowPlayingScreen
import app.hito.android.ui.player.QueueSheet
import app.hito.android.ui.settings.AboutScreen
import app.hito.android.ui.settings.AccountsSettingsScreen
import app.hito.android.ui.settings.MusicSettingsScreen
import app.hito.android.ui.settings.PlaybackSettingsScreen
import app.hito.android.ui.settings.PluginDetailScreen
import app.hito.android.ui.settings.PluginsScreen
import app.hito.android.ui.settings.PrivacyScreen
import app.hito.android.ui.settings.ProfileScreen
import app.hito.android.ui.settings.SettingsScreen
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.ArtistGroup
import app.hito.kit.connection.ServerAddress
import app.hito.kit.playback.ArtistIdentity
import app.hito.kit.playback.PlayerRoute
import app.hito.kit.playback.PlayerRoutes
import app.hito.kit.session.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MainScreen(address: ServerAddress, user: User) {
    val model = LocalAppModel.current
    val api = LocalHitoApi.current
    val player = LocalHitoPlayer.current
    val reduceMotion = LocalReduceMotion.current
    val unreachable by model.serverUnreachable.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val queueState = player?.queueState?.collectAsState()?.value

    var currentTab by remember { mutableStateOf(HitoTab.Home) }
    var showingNowPlaying by remember { mutableStateOf(false) }
    var showingQueue by remember { mutableStateOf(false) }
    var visited by remember { mutableStateOf(setOf(HitoTab.Home)) }
    val backStacks = remember {
        mutableStateMapOf<HitoTab, SnapshotStateList<HitoRoute>>().apply {
            HitoTab.entries.forEach { put(it, mutableStateListOf()) }
        }
    }
    var servicesArtist by remember { mutableStateOf<ArtistGroup?>(null) }
    var artistSheetTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }

    val navigator = remember {
        object : HitoNavigator {
            override fun navigate(route: HitoRoute) {
                backStacks.getOrPut(currentTab) { mutableStateListOf() }.add(route)
            }

            override fun pop() {
                val stack = backStacks[currentTab] ?: return
                if (stack.isNotEmpty()) {
                    stack.removeAt(stack.lastIndex)
                }
            }

            override fun selectTab(tab: HitoTab) {
                visited = visited + tab
                currentTab = tab
            }

            override fun openNowPlaying() {
                showingNowPlaying = true
            }

            override fun openQueue() {
                showingQueue = true
            }

            override fun dismissNowPlaying() {
                showingNowPlaying = false
            }

            override fun dismissQueue() {
                showingQueue = false
            }

            override fun goTo(route: PlayerRoute) {
                showingQueue = false
                showingNowPlaying = false
                backStacks.getOrPut(currentTab) { mutableStateListOf() }.add(route.toHitoRoute())
                HitoLogger.info("player", "player.go_to", "kind" to route.kind)
            }
        }
    }

    LaunchedEffect(player, currentTrack) {
        if (player == null || currentTrack == null) {
            showingQueue = false
            showingNowPlaying = false
        }
    }

    val activeStack = backStacks[currentTab]
    BackHandler(enabled = showingQueue || showingNowPlaying || !activeStack.isNullOrEmpty() || currentTab != HitoTab.Home) {
        when {
            showingQueue -> showingQueue = false
            showingNowPlaying -> showingNowPlaying = false
            !activeStack.isNullOrEmpty() -> activeStack.removeAt(activeStack.lastIndex)
            currentTab != HitoTab.Home -> currentTab = HitoTab.Home
        }
    }

    LaunchedEffect(currentTrack?.id, api) {
        val track = currentTrack ?: return@LaunchedEffect
        val currentApi = api ?: return@LaunchedEffect
        if (!PlayerRoutes(track = track).needsIdentity) return@LaunchedEffect
        if (servicesArtist?.recordingId == track.id) return@LaunchedEffect
        val started = System.nanoTime()
        var outcome = "unmatched"
        try {
            val found = ArtistIdentity(currentApi).group(track)
            servicesArtist = found
            if (found != null) outcome = "matched"
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            outcome = "failed"
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L
        HitoLogger.debug("player", "player.artist_link", "outcome" to outcome, "ms" to elapsedMs)
    }

    val routes = remember(currentTrack, queueState?.playlist, servicesArtist) {
        currentTrack?.let { track ->
            PlayerRoutes(
                track = track,
                playlist = queueState?.playlist,
                identity = if (servicesArtist?.recordingId == track.id) servicesArtist else null
            )
        }
    }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    CompositionLocalProvider(LocalNavigator provides navigator) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HitoColors.Ground)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .let { if (imeVisible) it.imePadding() else it }
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    HitoTab.entries.filter { visited.contains(it) }.forEach { tab ->
                        val active = tab == currentTab
                        val stack = backStacks.getOrPut(tab) { mutableStateListOf() }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .tabVisibility(active)
                        ) {
                            TabRootContent(
                                tab = tab,
                                user = user,
                                stack = stack,
                                active = active,
                                navigator = navigator,
                                onChooseArtist = { recordingId, credit ->
                                    artistSheetTarget = recordingId to credit
                                }
                            )
                        }
                    }
                }
                if (unreachable) {
                    UnreachableBanner()
                }
                if (!imeVisible) {
                    val activePlayer = player
                    val showMini = activePlayer != null && currentTrack != null
                    if (reduceMotion) {
                        if (activePlayer != null && currentTrack != null) {
                            MiniPlayer(
                                player = activePlayer,
                                routes = routes,
                                onGoTo = { navigator.goTo(it) },
                                onOpen = { showingNowPlaying = true }
                            )
                        }
                    } else {
                        AnimatedVisibility(
                            visible = showMini,
                            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
                            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 }
                        ) {
                            activePlayer?.let {
                                MiniPlayer(
                                    player = it,
                                    routes = routes,
                                    onGoTo = { route -> navigator.goTo(route) },
                                    onOpen = { showingNowPlaying = true }
                                )
                            }
                        }
                    }
                    HitoTabBar(
                        current = currentTab,
                        onSelect = { selected ->
                            if (selected == currentTab) {
                                backStacks[selected]?.clear()
                            } else {
                                navigator.selectTab(selected)
                            }
                        }
                    )
                }
            }

            if (reduceMotion) {
                val activePlayer = player
                if (showingNowPlaying && activePlayer != null) {
                    NowPlayingScreen(
                        player = activePlayer,
                        routes = routes,
                        openQueue = { showingQueue = true },
                        onGoTo = { navigator.goTo(it) },
                        onDismiss = { showingNowPlaying = false }
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = showingNowPlaying && player != null,
                    enter = slideInVertically(tween(260)) { it } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(180))
                ) {
                    player?.let {
                        NowPlayingScreen(
                            player = it,
                            routes = routes,
                            openQueue = { showingQueue = true },
                            onGoTo = { route -> navigator.goTo(route) },
                            onDismiss = { showingNowPlaying = false }
                        )
                    }
                }
            }

            val activeQueuePlayer = player
            if (showingQueue && activeQueuePlayer != null) {
                QueueSheet(
                    player = activeQueuePlayer,
                    onDismiss = { showingQueue = false }
                )
            }

            val currentArtistSheet = artistSheetTarget
            if (currentArtistSheet != null) {
                ArtistSheet(
                    recordingId = currentArtistSheet.first,
                    credit = currentArtistSheet.second,
                    onDismiss = { artistSheetTarget = null },
                    onChosen = { artistSheetTarget = null }
                )
            }
        }
    }
}

private fun Modifier.tabVisibility(active: Boolean): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            if (active) {
                placeable.place(0, 0)
            }
        }
    }
    .let { if (active) it else it.clearAndSetSemantics {} }

@Composable
private fun TabRootContent(
    tab: HitoTab,
    user: User,
    stack: List<HitoRoute>,
    active: Boolean,
    navigator: HitoNavigator,
    onChooseArtist: (recordingId: String, credit: String?) -> Unit
) {
    val topRoute = stack.lastOrNull()
    if (topRoute == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HitoColors.Ground)
                .statusBarsPadding()
        ) {
            when (tab) {
                HitoTab.Home -> HomeScreen(
                    user = user,
                    openSearch = { navigator.selectTab(HitoTab.Search) },
                    openDiscover = { navigator.selectTab(HitoTab.Discover) },
                    openPlugins = { navigator.selectTab(HitoTab.Plugins) }
                )
                HitoTab.Search -> SearchScreen(active = active)
                HitoTab.Discover -> DiscoverScreen(
                    openSearch = { navigator.selectTab(HitoTab.Search) }
                )
                HitoTab.Library -> LibraryScreen(active = active)
                HitoTab.Plugins -> PluginsScreen()
            }
        }
    } else {
        PushedContainer(
            title = pushedTitle(topRoute),
            backLabel = pushedBackLabel(topRoute),
            tint = pushedTint(topRoute),
            onBack = { navigator.pop() }
        ) {
            RouteScreenContent(
                route = topRoute,
                onChooseArtist = onChooseArtist
            )
        }
    }
}

@Composable
private fun RouteScreenContent(
    route: HitoRoute,
    onChooseArtist: (recordingId: String, credit: String?) -> Unit
) {
    when (route) {
        is HitoRoute.AlbumDetail -> AlbumScreen(album = route.album)
        is HitoRoute.TrackListRoute -> TrackListScreen(list = route.list)
        is HitoRoute.TrackDetail -> TrackScreen(track = route.track)
        is HitoRoute.ArtistDetail -> ArtistScreen(artist = route.artist)
        is HitoRoute.GenreDetail -> GenreScreen(
            genre = route.genre,
            onChooseArtist = onChooseArtist
        )
        is HitoRoute.ArtistGroupDetail -> ArtistGroupScreen(group = route.group)
        is HitoRoute.CatalogAlbum -> CatalogAlbumScreen(route = route.route)
        is HitoRoute.PlaylistDetail -> PlaylistScreen(
            playlist = route.playlist,
            editing = route.editing
        )
        is HitoRoute.PodcastDetail -> PodcastScreen(subscription = route.subscription)
        is HitoRoute.AudiobookDetail -> AudiobookScreen(route = route.route)
        is HitoRoute.PluginDetail -> PluginDetailScreen(initialConnection = route.connection)
        is HitoRoute.Settings -> when (route.page) {
            SettingsPage.Root -> SettingsScreen()
            SettingsPage.Profile -> ProfileScreen()
            SettingsPage.Privacy -> PrivacyScreen()
            SettingsPage.Music -> MusicSettingsScreen()
            SettingsPage.Playback -> PlaybackSettingsScreen()
            SettingsPage.Accounts -> AccountsSettingsScreen()
            SettingsPage.About -> AboutScreen()
        }
    }
}

private fun pushedTitle(route: HitoRoute): String? = when (route) {
    is HitoRoute.Settings -> if (route.page == SettingsPage.Root) null else route.page.title
    else -> null
}

private fun pushedBackLabel(route: HitoRoute): String? = when (route) {
    is HitoRoute.PluginDetail -> "Plugins"
    else -> null
}

private fun pushedTint(route: HitoRoute): Color = when (route) {
    is HitoRoute.PlaylistDetail -> HitoColors.Header
    else -> HitoColors.Ground
}

@Composable
fun PushedContainer(
    title: String? = null,
    backLabel: String? = null,
    tint: Color = HitoColors.Ground,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(tint)
                .statusBarsPadding()
                .padding(horizontal = 4.dp)
                .padding(bottom = if (title == null) 0.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (backLabel != null) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Back to $backLabel",
                            onClick = onBack
                        )
                        .padding(horizontal = 12.dp)
                        .semantics { contentDescription = "Back to $backLabel" },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HitoIcon(name = "chevron-left", size = 18.dp, tint = HitoColors.Focus)
                    Text(
                        text = backLabel,
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Focus
                    )
                }
            } else {
                HitoIconButton(
                    icon = "chevron-left",
                    label = "Back",
                    glyph = 22.dp,
                    onClick = onBack
                )
            }
            if (title != null) {
                Text(
                    text = title,
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            content()
        }
    }
}

@Composable
private fun HitoTabBar(
    current: HitoTab,
    onSelect: (HitoTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(HitoColors.Bar)
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(HitoColors.BarLine)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            HitoTab.entries.forEach { item ->
                val isSelected = item == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 52.dp)
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelect(item) }
                        )
                        .semantics { selected = isSelected },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                ) {
                    HitoIcon(
                        name = item.icon,
                        size = 22.dp,
                        tint = if (isSelected) HitoColors.Accent else HitoColors.Quiet
                    )
                    Text(
                        text = item.label,
                        style = if (isSelected) HitoTypography.tabCurrent else HitoTypography.tab,
                        color = if (isSelected) HitoColors.Text else HitoColors.Quiet,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun UnreachableBanner() {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (model.serverUnreachable.value) {
            delay(10_000L)
            model.checkLock()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HitoColors.Field)
            .border(1.dp, HitoColors.BarLine, RoundedCornerShape(10.dp))
            .padding(start = 14.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .border(1.5.dp, HitoColors.Warning, CircleShape)
        )
        Text(
            text = "Can't reach your server. Changes may not be saved yet.",
            style = HitoTypography.small,
            color = HitoColors.Text,
            modifier = Modifier.weight(1f)
        )
        TextAction(
            title = if (checking) "Checking…" else "Try again",
            horizontalPadding = 8.dp,
            onClick = {
                if (!checking) {
                    scope.launch {
                        checking = true
                        model.checkLock()
                        checking = false
                    }
                }
            }
        )
    }
}
