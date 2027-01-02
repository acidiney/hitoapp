package app.hito.android.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.core.SearchRow
import app.hito.android.core.formatDurationClock
import app.hito.android.core.toHitoRoute
import app.hito.android.player.HitoPlayer
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.settings.ImportSheet
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.PlaylistLink
import app.hito.kit.catalog.Playlists
import app.hito.kit.library.Album
import app.hito.kit.library.Artist
import app.hito.kit.library.Library
import app.hito.kit.library.RecentSearches
import app.hito.kit.library.SearchScope
import app.hito.kit.library.Track
import app.hito.kit.plugins.PluginConnection
import app.hito.kit.plugins.PluginResult
import app.hito.kit.plugins.Plugins
import app.hito.kit.plugins.SearchedServices
import app.hito.kit.plugins.ServiceResults
import app.hito.kit.plugins.ShownSongs
import app.hito.kit.plugins.cover
import app.hito.kit.profile.Privacy
import app.hito.kit.queue.lookup
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class RemoteSearchState {
    Idle,
    Searching,
    Failed,
    Credentials
}

private data class RemoteSearch(
    val query: String,
    val items: List<PluginResult> = emptyList(),
    val state: RemoteSearchState = RemoteSearchState.Searching,
    val hasMore: Boolean = false,
    val extending: Boolean = false,
    val note: String? = null
)

private data class RemoteSection(
    val plugin: PluginConnection,
    val answer: RemoteSearch,
    val items: List<PluginResult>
)

private data class Adoption(val key: ServiceResults.Key, val play: Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    active: Boolean = true,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val currentTrack = player?.currentTrack?.collectAsState()?.value
    val playerState = player?.state?.collectAsState()?.value
    val scope = rememberCoroutineScope()
    val resultList = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }

    var text by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val tracks = remember { FeedState<Track> { it.id } }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var searchScope by remember { mutableStateOf(SearchScope.ALL) }
    var searchable by remember { mutableStateOf<List<PluginConnection>>(emptyList()) }
    var services by remember { mutableStateOf(SearchedServices()) }
    var remotes by remember { mutableStateOf<Map<String, RemoteSearch>>(emptyMap()) }
    var searchFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var searchingLibrary by remember { mutableStateOf(false) }
    var adopting by remember { mutableStateOf<Set<Adoption>>(emptySet()) }
    var results by remember { mutableStateOf(ServiceResults()) }
    var importingLink by remember { mutableStateOf<String?>(null) }
    val recent by model.recentSearches.collectAsState()
    var recentPlay by remember { mutableStateOf(RecentPlay()) }

    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var menuAlbum by remember { mutableStateOf<Album?>(null) }
    var menuCollection by remember { mutableStateOf<CollectionMenuRequest?>(null) }

    val trimmed = text.trim()
    val looksLikePlaylist = remember(text) { PlaylistLink.looksLikePlaylist(text) }
    val query = if (PlaylistLink.looksLikePlaylist(trimmed)) "" else trimmed
    val songScope = searchScope == SearchScope.ALL || searchScope == SearchScope.TRACKS
    val asked = searchable.filter { songScope && services.isOn(it.id) }
    val shownSongs = ShownSongs(tracks.items)
    val sections = asked.map { plugin ->
        val answer = remotes[plugin.id]?.takeIf { it.query == query } ?: RemoteSearch(query)
        RemoteSection(
            plugin = plugin,
            answer = answer,
            items = shownSongs.unrepeated(answer.items) {
                results.wasUsed(ServiceResults.Key(plugin = plugin.id, result = it.id))
            }
        )
    }

    suspend fun extend(plugin: PluginConnection) {
        val currentApi = api ?: return
        val started = remotes[plugin.id] ?: return
        if (started.extending) return
        fun update(change: (RemoteSearch) -> RemoteSearch) {
            val current = remotes[plugin.id]
            if (current?.query == started.query) remotes = remotes + (plugin.id to change(current))
        }
        update { it.copy(extending = true, note = null) }
        try {
            val found = Plugins(currentApi).search(
                id = plugin.id,
                revision = plugin.revision,
                query = started.query,
                limit = SearchScope.SERVICE_LIMIT
            )
            results = results.knowing(found, plugin.id)
            update { current ->
                val known = current.items.map { it.id }.toSet()
                current.copy(
                    items = current.items + found.filter { it.id !in known },
                    hasMore = false,
                    extending = false
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val note = PluginTrouble.message(
                error,
                otherwise = "${plugin.name} couldn't load more results. Try again."
            )
            update { it.copy(extending = false, note = note) }
            model.handle(error)
        }
    }

    fun open(item: RecentSearches.Item, route: HitoRoute) {
        model.remember(item)
        navigator.navigate(route)
    }

    fun choose(item: RecentSearches.Item) {
        item.route?.let { return open(item, it.toHitoRoute()) }
        val currentApi = api ?: return
        val currentPlayer = player ?: return
        if (recentPlay.starting == item.id) return
        recentPlay = RecentPlay(starting = item.id)
        scope.launch {
            try {
                val track = Library(currentApi).lookup(listOf(item.target)).firstOrNull()
                if (recentPlay.starting != item.id) return@launch
                if (track == null) {
                    model.forget(item)
                    recentPlay = RecentPlay(problem = "“${item.title}” is no longer in your library.")
                } else {
                    recentPlay = RecentPlay()
                    currentPlayer.playFromSearch(track, among = listOf(track))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (recentPlay.starting == item.id) {
                    recentPlay = RecentPlay(problem = "“${item.title}” couldn't be played. Try again.")
                }
                model.handle(error)
            }
        }
    }

    suspend fun adopt(
        result: PluginResult,
        plugin: PluginConnection,
        key: ServiceResults.Key,
        play: Boolean
    ) {
        val currentApi = api ?: return
        val adoption = Adoption(key, play)
        if (adoption in adopting) return
        adopting = adopting + adoption
        try {
            val track = Plugins(currentApi).adopt(
                id = plugin.id,
                revision = plugin.revision,
                result = result.id
            )
            results = results.saving(track, key)
            if (!play) return
            if (!track.available) {
                results = results.explaining(
                    "No source is ready to play ${track.title} yet. It was added to your library.",
                    key
                )
            } else if (results.isChosen(key)) {
                player?.playFromSearch(track, among = listOf(track))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            results = results.explaining(
                PluginTrouble.message(
                    error,
                    otherwise = "${plugin.name} couldn't add ${result.title}. Try again."
                ),
                key
            )
            model.handle(error)
        } finally {
            adopting = adopting - adoption
        }
    }

    LaunchedEffect(query) { recentPlay = recentPlay.copy(problem = null) }

    var browsing by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query, resultList.isScrollInProgress) {
        if (resultList.isScrollInProgress) browsing = true
    }
    SideEffect {
        if (!browsing && !resultList.isScrollInProgress) resultList.requestScrollToItem(0)
    }

    LaunchedEffect(active) {
        if (active) {
            runCatching { focusRequester.requestFocus() }
        } else {
            focusManager.clearFocus()
        }
    }

    LaunchedEffect(api, active) {
        val currentApi = api
        if (!active || currentApi == null) return@LaunchedEffect
        coroutineScope {
            val choice = async {
                try {
                    Privacy(currentApi).lookups().automaticServiceSearch
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            }
            val loaded = async {
                try {
                    Plugins(currentApi).load()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            }
            services = services.copy(automatic = choice.await() ?: false)
            loaded.await()?.let { searchable = SearchedServices.ordered(it.connections) }
        }
    }

    LaunchedEffect(query, attempt, api) {
        searchFailed = false
        val currentApi = api
        if (query.isEmpty() || currentApi == null) {
            searchingLibrary = false
            tracks.clear()
            artists = emptyList()
            albums = emptyList()
            return@LaunchedEffect
        }
        searchingLibrary = true
        try {
            delay(250L)
            val library = Library(currentApi)
            tracks.reset { library.tracks(offset = it, search = query) }
            val (matchedArtists, matchedAlbums) = coroutineScope {
                val foundArtists = async {
                    try {
                        library.artists(offset = 0, search = query).items
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                }
                val foundAlbums = async {
                    try {
                        library.albums(offset = 0, search = query).items
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                }
                tracks.more(model)
                foundArtists.await() to foundAlbums.await()
            }
            artists = matchedArtists ?: emptyList()
            albums = matchedAlbums ?: emptyList()
            searchFailed = matchedArtists == null || matchedAlbums == null || tracks.failed
        } finally {
            searchingLibrary = false
        }
    }

    LaunchedEffect(query, asked.map { it.id }, api) {
        if (remotes.values.any { it.query != query }) {
            remotes = emptyMap()
            results = results.startingSearch()
        }
        val currentApi = api
        val waiting = asked.filter { remotes[it.id]?.state != RemoteSearchState.Idle }
        if (query.isEmpty() || waiting.isEmpty() || currentApi == null) return@LaunchedEffect
        remotes = remotes + waiting.associate { it.id to RemoteSearch(query) }
        delay(350L)
        coroutineScope {
            waiting.forEach { plugin ->
                launch {
                    try {
                        val found = Plugins(currentApi).search(
                            id = plugin.id,
                            revision = plugin.revision,
                            query = query,
                            limit = SearchScope.SERVICE_PAGE
                        )
                        results = results.knowing(found, plugin.id)
                        remotes = remotes + (
                            plugin.id to RemoteSearch(
                                query = query,
                                items = found,
                                state = RemoteSearchState.Idle,
                                hasMore = found.size >= SearchScope.SERVICE_PAGE
                            )
                            )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        val state = if (error is HitoAPI.Problem.CredentialsRequired) {
                            RemoteSearchState.Credentials
                        } else {
                            RemoteSearchState.Failed
                        }
                        remotes = remotes + (plugin.id to RemoteSearch(query, state = state))
                        model.handle(error)
                    }
                }
            }
        }
    }

    val topKind = remember(query, tracks.items.size, albums.size, artists) {
        if (query.isEmpty()) {
            null
        } else {
            SearchScope.topKind(
                query = query,
                tracks = tracks.items.size,
                albums = albums.size,
                artistNames = artists.map { it.name }
            )
        }
    }

    val topArtist = remember(topKind, query, artists) {
        if (topKind != SearchScope.Top.ARTIST) {
            null
        } else {
            val wanted = foldSearch(query)
            artists.firstOrNull { foldSearch(it.name) == wanted } ?: artists.firstOrNull()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .statusBarsPadding()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .defaultMinSize(minHeight = 48.dp)
                .clip(CircleShape)
                .background(HitoColors.Field)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) HitoColors.Accent else HitoColors.Line,
                    shape = CircleShape
                )
                .padding(start = 16.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HitoIcon(name = "search", size = 18.dp, tint = HitoColors.Quiet)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = "Search" },
                textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                singleLine = true,
                cursorBrush = SolidColor(HitoColors.Focus),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(
                    onSearch = { focusManager.clearFocus() }
                ),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = "Search, or paste a playlist link",
                                style = HitoTypography.body,
                                color = HitoColors.Quiet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (text.isNotEmpty()) {
                HitoIconButton(
                    icon = "close",
                    label = "Clear search",
                    color = HitoColors.Quiet,
                    onClick = { text = "" }
                )
            }
            if (focused) {
                TextAction(
                    title = "Done",
                    horizontalPadding = 8.dp,
                    onClick = { focusManager.clearFocus() }
                )
            }
        }

        if (looksLikePlaylist) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(HitoColors.Field)
                    .padding(12.dp)
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HitoIcon(name = "link", size = 20.dp, tint = HitoColors.Focus)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${PlaylistLink.service(text) ?: "Playlist"} playlist link",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text
                    )
                    Text(
                        text = "Follow it or copy it",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Accent)
                        .clickable(role = Role.Button) { importingLink = trimmed }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Open",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.OnAccent
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.semantics { contentDescription = "Search scope" }
        ) {
            items(SearchScope.entries, key = { it.id }) { option ->
                val on = searchScope == option
                FilterChipPill(
                    title = option.label,
                    selected = on,
                    onClick = { searchScope = option }
                )
            }
        }

        if (searchable.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "your_library_badge") {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Field)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Your library",
                            style = HitoTypography.smallMedium,
                            color = HitoColors.Text
                        )
                    }
                }
                items(searchable, key = { it.id }) { plugin ->
                    val on = songScope && services.isOn(plugin.id)
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(CircleShape)
                            .background(if (on) HitoColors.Field else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (on) HitoColors.Accent else HitoColors.Line,
                                shape = CircleShape
                            )
                            .clickable(role = Role.Button) {
                                services = services.turning(plugin.id, on = !on)
                                if (!on && (searchScope == SearchScope.ALBUMS || searchScope == SearchScope.ARTISTS)) {
                                    searchScope = SearchScope.ALL
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .semantics {
                                contentDescription = "Also search ${plugin.name}"
                                selected = on
                            },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (on) {
                            HitoIcon(name = "check", size = 14.dp, tint = HitoColors.Focus)
                        }
                        Text(
                            text = plugin.name,
                            style = HitoTypography.smallMedium,
                            color = HitoColors.Text
                        )
                    }
                }
            }
        }

        LazyColumn(
            state = resultList,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (query.isEmpty()) {
                recentSearches(
                    recent = recent,
                    play = recentPlay,
                    currentTrack = currentTrack?.id,
                    onChoose = { choose(it) },
                    onForget = model::forget,
                    onClear = model::forgetSearches
                )
            } else if (searchFailed && tracks.items.isEmpty() && artists.isEmpty() && albums.isEmpty()) {
                item(key = "search_failed") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Your library couldn't be searched",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Hito didn't get an answer.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                            TextAction(title = "Try again") { attempt += 1 }
                        }
                    }
                }
            } else if (tracks.items.isEmpty() && artists.isEmpty() && albums.isEmpty() && !tracks.loading && !searchingLibrary) {
                item(key = "no_matches") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Nothing in your library matches “$query”",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Text(
                            text = "Check the spelling, or try fewer words.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }
            } else {
                if (searchScope == SearchScope.ALL) {
                    when (topKind) {
                        SearchScope.Top.ARTIST -> {
                            val top = topArtist
                            if (top != null) {
                                item(key = "top_artist_${top.id}") {
                                    TopArtistCard(
                                        artist = top,
                                        onOpen = { open(RecentSearches.Item.of(top), HitoRoute.ArtistDetail(top)) },
                                        onLongClick = { menuCollection = artistCollectionMenuRequest(top) },
                                        onPlay = {
                                            val currentApi = api ?: return@TopArtistCard
                                            model.remember(RecentSearches.Item.of(top))
                                            scope.launch {
                                                try {
                                                    val page = Library(currentApi).tracks(offset = 0, artist = top.id)
                                                    player?.play(page.items, at = 0, from = top.name)
                                                } catch (error: CancellationException) {
                                                    throw error
                                                } catch (error: Exception) {
                                                    model.handle(error)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        SearchScope.Top.TRACK -> {
                            val first = tracks.items.firstOrNull()
                            if (first != null) {
                                item(key = "top_track_${first.id}") {
                                    TopTrackCard(
                                        track = first,
                                        onPlay = { player?.playFromSearch(first, among = listOf(first)) },
                                        onLongClick = { menuTrack = first }
                                    )
                                }
                            }
                        }
                        SearchScope.Top.ALBUM -> {
                            val first = albums.firstOrNull()
                            if (first != null) {
                                item(key = "top_album_${first.id}") {
                                    TopAlbumCard(
                                        album = first,
                                        onClick = { open(RecentSearches.Item.of(first), HitoRoute.AlbumDetail(first)) },
                                        onLongClick = { menuAlbum = first }
                                    )
                                }
                            }
                        }
                        null -> Unit
                    }
                }

                if ((searchScope == SearchScope.ALL || searchScope == SearchScope.TRACKS) && tracks.items.isNotEmpty()) {
                    val limited = searchScope == SearchScope.ALL
                    val shown = if (limited) tracks.items.take(SearchScope.TRACK_PREVIEW) else tracks.items
                    item(key = "tracks_heading") {
                        Text(
                            text = "Tracks",
                            style = HitoTypography.heading,
                            color = HitoColors.Text,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .semantics { heading() }
                        )
                    }
                    itemsIndexed(shown, key = { _, track -> "track_${track.id}" }) { _, track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = { player?.playFromSearch(track, among = shown) },
                                    onLongClick = { menuTrack = track }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SearchRow(
                                track = track,
                                isCurrent = currentTrack?.id == track.id,
                                modifier = Modifier.weight(1f)
                            )
                            if (!track.isPlayable) {
                                FindButton(
                                    track = track,
                                    onFound = { tracks.replace(track.id, it) }
                                )
                            }
                            HitoIconButton(
                                icon = "more-vertical",
                                label = "More actions for ${track.title}",
                                color = HitoColors.Quiet,
                                onClick = { menuTrack = track }
                            )
                        }
                    }
                    if (limited) {
                        val totalCount = tracks.total
                        val hasMorePreview = if (totalCount != null) totalCount > shown.size else tracks.items.size > shown.size
                        if (hasMorePreview) {
                            item(key = "show_all_tracks") {
                                TextAction(title = "Show all ${totalCount ?: tracks.items.size} tracks") {
                                    searchScope = SearchScope.TRACKS
                                }
                            }
                        }
                    } else {
                        item(key = "tracks_footer") {
                            FeedFooter(feed = tracks)
                        }
                    }
                }

                if ((searchScope == SearchScope.ALL || searchScope == SearchScope.ALBUMS) && albums.isNotEmpty()) {
                    item(key = "albums_heading") {
                        Text(
                            text = "Albums",
                            style = HitoTypography.heading,
                            color = HitoColors.Text,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .semantics { heading() }
                        )
                    }
                    item(key = "albums_row") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(albums, key = { it.id }) { album ->
                                AlbumCard(
                                    album = album,
                                    width = 132.dp,
                                    onClick = { open(RecentSearches.Item.of(album), HitoRoute.AlbumDetail(album)) },
                                    onLongClick = { menuAlbum = album }
                                )
                            }
                        }
                    }
                }

                val otherArtists = if (searchScope == SearchScope.ARTISTS) {
                    artists
                } else {
                    artists.filter { it.id != topArtist?.id }
                }
                if ((searchScope == SearchScope.ALL || searchScope == SearchScope.ARTISTS) && otherArtists.isNotEmpty()) {
                    item(key = "artists_heading") {
                        Text(
                            text = "Artists",
                            style = HitoTypography.heading,
                            color = HitoColors.Text,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .semantics { heading() }
                        )
                    }
                    items(otherArtists, key = { "artist_${it.id}" }) { artist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = { open(RecentSearches.Item.of(artist), HitoRoute.ArtistDetail(artist)) },
                                    onLongClick = { menuCollection = artistCollectionMenuRequest(artist) }
                                )
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(HitoColors.Tile)
                                    .clearAndSetSemantics {},
                                contentAlignment = Alignment.Center
                            ) {
                                HitoIcon(name = "person", size = 20.dp, tint = HitoColors.CoverMark)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = artist.name,
                                    style = HitoTypography.body,
                                    color = HitoColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = artist.countLabel,
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
                        }
                    }
                }
            }

            if (query.isNotEmpty()) sections.forEach { section ->
                val selectedPlugin = section.plugin
                val answer = section.answer
                val limited = searchScope == SearchScope.ALL && sections.size > 1
                val shown = if (limited) section.items.take(SearchScope.SERVICE_PREVIEW) else section.items
                item(key = "remote_heading_${selectedPlugin.id}") {
                    Text(
                        text = "From ${selectedPlugin.name}",
                        style = HitoTypography.heading,
                        color = HitoColors.Text,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .semantics { heading() }
                    )
                }

                when {
                    answer.state == RemoteSearchState.Searching && section.items.isEmpty() -> {
                        item(key = "remote_searching_${selectedPlugin.id}") {
                            Text(
                                text = "Searching ${selectedPlugin.name}…",
                                style = HitoTypography.small,
                                color = HitoColors.Soft,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                    answer.state == RemoteSearchState.Failed -> {
                        item(key = "remote_failed_${selectedPlugin.id}") {
                            Text(
                                text = "${selectedPlugin.name} couldn't be searched. Your other results are unaffected.",
                                style = HitoTypography.small,
                                color = HitoColors.Alert,
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                    answer.state == RemoteSearchState.Credentials -> {
                        item(key = "remote_credentials_${selectedPlugin.id}") {
                            Text(
                                text = "${HitoAPI.Problem.CREDENTIALS_MESSAGE} Open Plugins to sign in again.",
                                style = HitoTypography.small,
                                color = HitoColors.Alert,
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                    answer.items.isNotEmpty() && section.items.isEmpty() -> {
                        item(key = "remote_repeated_${selectedPlugin.id}") {
                            Text(
                                text = "Everything ${selectedPlugin.name} found is already shown above.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                    answer.items.isEmpty() -> {
                        item(key = "remote_empty_${selectedPlugin.id}") {
                            Text(
                                text = "Nothing on ${selectedPlugin.name} matches “$query”.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                }

                items(shown, key = { "remote_${selectedPlugin.id}_${it.id}" }) { result ->
                    val detailParts = buildList {
                        result.knownArtist?.let { add(it) }
                        result.durationMs?.let { add(formatDurationClock(it)) }
                    }.joinToString(" · ")

                    val key = ServiceResults.Key(plugin = selectedPlugin.id, result = result.id)
                    val isCurrent = results.isCurrent(key, playing = currentTrack?.id)
                    val playing = isCurrent && playerState == HitoPlayer.State.Playing
                    val starting = Adoption(key, play = true) in adopting ||
                        (isCurrent && playerState == HitoPlayer.State.Loading)

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val cover = selectedPlugin.cover(result)
                            if (cover != null) {
                                Cover(path = cover.path, query = cover.query, size = 44.dp)
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(HitoColors.Raised)
                                        .clearAndSetSemantics {}
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = result.title,
                                    style = HitoTypography.bodyStrong,
                                    color = if (isCurrent) HitoColors.Focus else HitoColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = detailParts,
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if ("sources" in selectedPlugin.capabilities) {
                                RoundActionButton(
                                    icon = if (playing) "pause" else "play",
                                    label = "${if (playing) "Pause" else "Play"} ${result.title}",
                                    busy = starting,
                                    onClick = {
                                        val currentPlayer = player ?: return@RoundActionButton
                                        val next = results.play(key, playing = currentPlayer.current?.id)
                                        results = results.choosing(key)
                                        when (next) {
                                            ServiceResults.Play.Toggle -> currentPlayer.toggle()
                                            is ServiceResults.Play.Start ->
                                                currentPlayer.playFromSearch(next.track, among = listOf(next.track))
                                            ServiceResults.Play.Add ->
                                                scope.launch { adopt(result, selectedPlugin, key, play = true) }
                                        }
                                    }
                                )
                            }
                            if (results.track(key) == null) {
                                RoundActionButton(
                                    icon = "plus",
                                    label = "Add ${result.title} to your library",
                                    busy = Adoption(key, play = false) in adopting,
                                    onClick = { scope.launch { adopt(result, selectedPlugin, key, play = false) } }
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .semantics { contentDescription = "${result.title} is in your library" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(name = "check", size = 16.dp, tint = HitoColors.Soft)
                                }
                            }
                        }
                        val note = results.note(key)
                        if (note != null) {
                            Text(
                                text = note,
                                style = HitoTypography.small,
                                color = HitoColors.Alert,
                                modifier = Modifier
                                    .padding(start = 56.dp, bottom = 8.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                }

                if (answer.note != null) {
                    item(key = "remote_note_${selectedPlugin.id}") {
                        Text(
                            text = answer.note,
                            style = HitoTypography.small,
                            color = HitoColors.Alert,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                }

                if (limited && (section.items.size > shown.size || answer.hasMore)) {
                    item(key = "remote_all_${selectedPlugin.id}") {
                        TextAction(title = "See all results from ${selectedPlugin.name}") {
                            searchScope = SearchScope.TRACKS
                        }
                    }
                } else if (!limited && answer.hasMore) {
                    item(key = "remote_more_${selectedPlugin.id}") {
                        TextAction(
                            title = if (answer.extending) {
                                "Searching ${selectedPlugin.name}…"
                            } else {
                                "Show more from ${selectedPlugin.name}"
                            }
                        ) {
                            scope.launch { extend(selectedPlugin) }
                        }
                    }
                }
            }
        }
    }

    val linkToImport = importingLink
    if (linkToImport != null) {
        ImportSheet(
            initialLink = linkToImport,
            onDismiss = { importingLink = null },
            onAdded = { id ->
                importingLink = null
                val currentApi = api ?: return@ImportSheet
                scope.launch {
                    val found = try {
                        Playlists(currentApi).list().firstOrNull { it.id == id }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    if (found != null) {
                        navigator.navigate(HitoRoute.PlaylistDetail(found))
                    }
                }
            }
        )
    }

    TrackItemMenuSheet(
        track = menuTrack,
        onDismiss = { menuTrack = null }
    )
    AlbumItemMenuSheet(
        album = menuAlbum,
        onDismiss = { menuAlbum = null }
    )
    CollectionItemMenuSheet(
        request = menuCollection,
        onDismiss = { menuCollection = null }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopArtistCard(
    artist: Artist,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onPlay: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onLongClick
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(HitoColors.Tile)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(name = "person", size = 28.dp, tint = HitoColors.CoverMark)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Top result",
                style = HitoTypography.label,
                color = HitoColors.Focus
            )
            Text(
                text = artist.name,
                style = HitoTypography.result,
                color = HitoColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Artist · ${artist.countLabel} in your library",
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(HitoColors.Accent)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Play ${artist.name}",
                    onClick = onPlay
                )
                .semantics { contentDescription = "Play ${artist.name}" },
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(name = "play", size = 16.dp, tint = HitoColors.OnAccent)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopTrackCard(
    track: Track,
    onPlay: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onLongClick
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(path = track.artworkPath, size = 64.dp, radius = 8.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Top result",
                style = HitoTypography.label,
                color = HitoColors.Focus
            )
            Text(
                text = track.title,
                style = HitoTypography.result,
                color = HitoColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Track · ${track.artist}",
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(HitoColors.Accent)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Play ${track.title}",
                    onClick = onPlay
                )
                .semantics { contentDescription = "Play ${track.title}" },
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(name = "play", size = 16.dp, tint = HitoColors.OnAccent)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopAlbumCard(
    album: Album,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val detail = listOfNotNull("Album", album.credit).joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(path = album.artworkPath, size = 64.dp, radius = 8.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Top result",
                style = HitoTypography.label,
                color = HitoColors.Focus
            )
            Text(
                text = album.title,
                style = HitoTypography.result,
                color = HitoColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
    }
}

private val DiacriticsPattern: Regex = Regex("\\p{InCombiningDiacriticalMarks}+")

private fun foldSearch(text: String): String {
    val normalized = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
    return DiacriticsPattern.replace(normalized, "").lowercase(Locale.getDefault())
}
