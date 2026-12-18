package app.hito.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.FollowInterval
import app.hito.kit.catalog.PlaylistLink
import app.hito.kit.catalog.PlaylistMode
import app.hito.kit.catalog.Playlists
import app.hito.kit.plugins.PluginConnection
import app.hito.kit.plugins.Plugins
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(
    initialLink: String = "",
    onDismiss: () -> Unit,
    onAdded: (String) -> Unit
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var link by remember { mutableStateOf(initialLink) }
    var connections by remember { mutableStateOf<List<PluginConnection>?>(null) }
    var following by remember { mutableStateOf(true) }
    var interval by remember { mutableStateOf(FollowInterval.DAILY) }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf(UUID.randomUUID()) }
    var intervalMenuOpen by remember { mutableStateOf(false) }

    val connection = remember(connections, link) {
        connections?.let { PlaylistLink.connection(forReference = link, among = it) }
    }
    val service = remember(link, connection) {
        PlaylistLink.service(of = link) ?: connection?.name ?: "the service"
    }
    val trimmedLink = link.trim()
    val ready = !working && connection != null && trimmedLink.isNotEmpty()

    suspend fun load() {
        val currentApi = api ?: return
        try {
            connections = Plugins(currentApi).load().connections
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            connections = emptyList()
            problem = "Hito couldn't load your plugins. Try again."
            model.handle(error)
        }
    }

    suspend fun add() {
        val currentApi = api ?: return
        val matched = connection ?: return
        working = true
        problem = null
        try {
            val mode = if (following) PlaylistMode.Follow(interval) else PlaylistMode.Copy
            val id = Playlists(currentApi).add(
                reference = link,
                from = matched,
                asMode = mode,
                request = request
            )
            onAdded(id)
            onDismiss()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = PlaylistLink.problem(error, service = service, following = following)
            if (error is HitoAPI.Problem.SignedOut || error is HitoAPI.Problem.Locked) {
                model.handle(error)
            }
        } finally {
            working = false
        }
    }

    LaunchedEffect(api) {
        load()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Field,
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
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Import a playlist",
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Playlist link",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HitoColors.Ground)
                        .border(1.dp, HitoColors.Line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HitoIcon(name = "link", size = 18.dp, tint = HitoColors.Focus)
                    BasicTextField(
                        value = link,
                        onValueChange = { next ->
                            link = next
                            request = UUID.randomUUID()
                            problem = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .semantics { contentDescription = "Playlist link" },
                        textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                        singleLine = true,
                        cursorBrush = SolidColor(HitoColors.Focus),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (link.isEmpty()) {
                                    Text(
                                        text = "Paste a Spotify or YouTube playlist link",
                                        style = HitoTypography.small,
                                        color = HitoColors.Quiet
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }
            }

            val loadedConnections = connections
            if (loadedConnections == null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = HitoColors.Soft,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                }
            } else if (loadedConnections.all { "playlists" !in it.capabilities }) {
                Text(
                    text = "No connected plugin can add playlists. Connect one in Plugins, then try again.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            } else if (connection != null && trimmedLink.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(HitoColors.Raised)
                        .padding(12.dp)
                        .semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(HitoColors.Tile),
                        contentAlignment = Alignment.Center
                    ) {
                        HitoIcon(name = "playlist", size = 24.dp, tint = HitoColors.CoverMark)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "$service playlist",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Text(
                            text = "Through ${connection.name}",
                            style = HitoTypography.small,
                            color = HitoColors.Quiet
                        )
                    }
                }
            } else if (trimmedLink.isNotEmpty()) {
                Text(
                    text = "No connected plugin matches this link. Use a link from a service you've connected.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }

            if (connection != null && trimmedLink.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "How to add it",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                    ModeCard(
                        title = "Follow",
                        detail = "Stays the same as on $service. You can't edit it.",
                        selected = following,
                        onChoose = {
                            if (!following) {
                                following = true
                                request = UUID.randomUUID()
                            }
                        }
                    )
                    ModeCard(
                        title = "Copy",
                        detail = "Yours to edit. It won't change when $service does.",
                        selected = !following,
                        onChoose = {
                            if (following) {
                                following = false
                                request = UUID.randomUUID()
                            }
                        }
                    )
                }

                if (following) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "While you follow it",
                            style = HitoTypography.small,
                            color = HitoColors.Quiet
                        )
                        Box {
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, HitoColors.Line, CircleShape)
                                    .clickable(role = Role.Button, onClick = { intervalMenuOpen = true })
                                    .padding(start = 16.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Check",
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                                Text(
                                    text = interval.label,
                                    style = HitoTypography.smallMedium,
                                    color = HitoColors.Text
                                )
                                HitoIcon(name = "chevron-down", size = 14.dp, tint = HitoColors.Text)
                            }
                            DropdownMenu(
                                expanded = intervalMenuOpen,
                                onDismissRequest = { intervalMenuOpen = false },
                                modifier = Modifier.background(HitoColors.Menu)
                            ) {
                                FollowInterval.entries.forEach { every ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = every.label,
                                                style = HitoTypography.small,
                                                color = HitoColors.Text
                                            )
                                        },
                                        onClick = {
                                            interval = every
                                            intervalMenuOpen = false
                                        }
                                    )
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
                ) {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = Color(0xFFF6D3CA)
                    )
                }
            }

            val actionLabel = if (working) {
                if (following) "Following…" else "Copying…"
            } else {
                if (following) "Follow playlist" else "Copy playlist"
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .alpha(if (ready) 1f else 0.45f)
                    .background(HitoColors.Accent)
                    .clickable(
                        enabled = ready,
                        role = Role.Button,
                        onClick = { scope.launch { add() } }
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionLabel,
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.OnAccent
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .border(1.dp, HitoColors.Line, CircleShape)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Cancel",
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Text
                )
            }
        }
    }
}

@Composable
fun ModeCard(
    title: String,
    detail: String,
    selected: Boolean,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) HitoColors.Chosen else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (selected) HitoColors.Accent else HitoColors.Line,
                shape = shape
            )
            .clickable(role = Role.RadioButton, onClick = onChoose)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .size(16.dp)
                .border(
                    width = 1.5.dp,
                    color = if (selected) HitoColors.Accent else HitoColors.Quiet,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Accent)
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = HitoTypography.bodyStrong,
                color = HitoColors.Text
            )
            Text(
                text = detail,
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }
    }
}
