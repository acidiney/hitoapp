package app.hito.android.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalNavigator
import app.hito.android.core.SettingsPage
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.FigtreeFontFamily
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.plugins.PluginConnection
import app.hito.kit.plugins.PluginOffer
import app.hito.kit.plugins.PluginState
import app.hito.kit.plugins.Plugins
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<PluginState?>(null) }
    var failed by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf<PluginOffer?>(null) }

    suspend fun load(isRefresh: Boolean = false) {
        val currentApi = api ?: return
        if (isRefresh) {
            refreshing = true
        }
        failed = false
        try {
            state = Plugins(currentApi).load()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (state == null) {
                failed = true
            }
            model.handle(error)
        } finally {
            refreshing = false
        }
    }

    LaunchedEffect(api) {
        load()
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { load(isRefresh = true) } },
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Plugins",
                style = HitoTypography.title,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )

            val loaded = state
            if (loaded != null && loaded.connections.isEmpty()) {
                Text(
                    text = "Your library plays local files on its own. Connect a plugin to search, play and follow music you don't have files for.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }

            if (loaded != null) {
                PowersSection(loaded)
                ConnectionsSection(
                    state = loaded,
                    onSelectConnection = { connection ->
                        navigator.navigate(HitoRoute.PluginDetail(connection))
                    },
                    onConnectOffer = { offer ->
                        connecting = offer
                    }
                )
                if (loaded.connections.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(HitoColors.Field)
                            .clickable(
                                role = Role.Button,
                                onClick = { navigator.navigate(HitoRoute.Settings(SettingsPage.Playback)) }
                            )
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Playback order",
                                style = HitoTypography.bodyStrong,
                                color = HitoColors.Text
                            )
                            Text(
                                text = "Which source plays first when a track has several. A source you choose for one track always wins.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft
                            )
                        }
                        HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
                    }
                }
            } else if (failed) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Plugins didn't load.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                    TextAction(title = "Try again") {
                        scope.launch { load() }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = HitoColors.Soft,
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                }
            }
        }
    }

    val offer = connecting
    if (offer != null) {
        ConnectSheet(
            offer = offer,
            onConnected = { scope.launch { load() } },
            onDismiss = { connecting = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PowersSection(state: PluginState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "What your plugins power",
            style = HitoTypography.smallStrong,
            color = HitoColors.Quiet,
            modifier = Modifier
                .padding(bottom = 4.dp)
                .semantics { heading() }
        )
        state.powers.forEach { power ->
            val on = power.providers.isNotEmpty()
            val statusText = if (on) power.providers.joinToString(", ") else "Not offered here yet"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 40.dp)
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = power.name,
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .then(
                                    if (on) {
                                        Modifier.background(HitoColors.Soft)
                                    } else {
                                        Modifier.border(1.5.dp, HitoColors.Quiet, CircleShape)
                                    }
                                )
                        )
                        Text(
                            text = statusText,
                            style = HitoTypography.small,
                            color = if (on) HitoColors.Text else HitoColors.Quiet,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
            }
        }
    }
}

@Composable
private fun ConnectionsSection(
    state: PluginState,
    onSelectConnection: (PluginConnection) -> Unit,
    onConnectOffer: (PluginOffer) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Your connections",
            style = HitoTypography.smallStrong,
            color = HitoColors.Quiet,
            modifier = Modifier.semantics { heading() }
        )
        if (state.connections.isEmpty()) {
            Text(
                text = "You haven't connected a plugin yet.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }
        state.connections.forEach { connection ->
            val ok = connection.health == PluginConnection.Health.OK && !connection.needsSignIn
            val statusText = connectionStatus(connection)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 60.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(HitoColors.Field)
                    .clickable(role = Role.Button, onClick = { onSelectConnection(connection) })
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PluginTile(name = connection.name)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = connection.name,
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        style = HitoTypography.small,
                        color = if (ok) HitoColors.Quiet else HitoColors.Warning,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HitoIcon(name = "chevron-right", size = 18.dp, tint = HitoColors.Quiet)
            }
        }

        if (state.available.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .semantics(mergeDescendants = true) {}
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val radius = 16.dp.toPx()
                    drawRoundRect(
                        color = HitoColors.Line,
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(4.dp.toPx(), 3.dp.toPx()),
                                0f
                            )
                        )
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Available on this server",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text
                    )
                    Text(
                        text = availableSummary(state),
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
            }
        } else {
            Text(
                text = "Available on this server",
                style = HitoTypography.smallStrong,
                color = HitoColors.Quiet,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .semantics { heading() }
            )
            state.available.forEach { offer ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(HitoColors.Field)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PluginTile(name = offer.name)
                        Column {
                            Text(
                                text = offer.name,
                                style = HitoTypography.bodyBold,
                                color = HitoColors.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Not connected",
                                style = HitoTypography.small,
                                color = HitoColors.Quiet
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Accent)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Connect ${offer.name}",
                                onClick = { onConnectOffer(offer) }
                            )
                            .semantics { contentDescription = "Connect ${offer.name}" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Connect",
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.OnAccent
                        )
                    }
                }
            }
            Text(
                text = "Connections are yours only.",
                style = HitoTypography.small,
                color = HitoColors.Quiet
            )
        }
    }
}

private fun connectionStatus(connection: PluginConnection): String {
    val notice = connection.notice
    if (notice != null) return notice.title
    return if (connection.needsSignIn) {
        "Needs sign-in · ${connection.summary}"
    } else {
        connection.summary
    }
}

private fun availableSummary(state: PluginState): String {
    if (state.available.isNotEmpty()) {
        return "${state.available.joinToString(", ") { it.name }} can be connected."
    }
    if (state.connections.isEmpty()) {
        return "Your administrator hasn't offered any plugins yet."
    }
    val prefix = if (state.connections.size == 2) "Both" else "All"
    return "$prefix connected. New plugins show up here to connect."
}

@Composable
fun PluginTile(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    val tone = remember(name) { PluginTone.forName(name) }
    val corner = if (size == 40.dp) 10.dp else 16.dp
    val fontSize = if (size == 40.dp) 18.sp else 26.sp
    val letter = name.trim().take(1).uppercase()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(tone.fill)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = letter,
            fontFamily = FigtreeFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            color = tone.ink
        )
    }
}

private data class PluginTone(
    val fill: Color,
    val ink: Color
) {
    companion object {
        private val known: Map<String, Pair<Long, Long>> = mapOf(
            "youtube" to (0xFF5A2A4FL to 0xFFE7A3C8L),
            "spotify" to (0xFF1F4A43L to 0xFF8FD9C4L)
        )
        private val palette: List<Pair<Long, Long>> = listOf(
            0xFF2A3A5CL to 0xFFA9BCF0L,
            0xFF4A3A1FL to 0xFFE8C98AL,
            0xFF3D2F5AL to 0xFFC5B0EEL,
            0xFF3A4A22L to 0xFFBFDC8AL
        )

        fun forName(name: String): PluginTone {
            val key = name.trim().lowercase().split(" ").firstOrNull().orEmpty()
            var hash = 0u
            for (scalar in key.codePoints()) {
                hash = hash * 31u + scalar.toUInt()
            }
            val pair = known[key] ?: palette[(hash % palette.size.toUInt()).toInt()]
            return PluginTone(fill = Color(pair.first), ink = Color(pair.second))
        }
    }
}
