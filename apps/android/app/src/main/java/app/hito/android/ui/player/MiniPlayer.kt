package app.hito.android.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.core.LocalReduceMotion
import app.hito.android.player.HitoPlayer
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.playback.PlayerRoute
import app.hito.kit.playback.PlayerRoutes

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayer(
    player: HitoPlayer,
    routes: PlayerRoutes?,
    onGoTo: (PlayerRoute) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track by player.currentTrack.collectAsState()
    val currentTrack = track ?: return
    val state by player.state.collectAsState()
    val buffering by player.buffering.collectAsState()
    val retrying by player.retrying.collectAsState()
    val notice by player.notice.collectAsState()
    val sourceLabel by player.sourceLabel.collectAsState()
    val queueState by player.queueState.collectAsState()
    val reduceMotion = LocalReduceMotion.current

    var menuExpanded by remember { mutableStateOf(false) }
    var artistPickerExpanded by remember { mutableStateOf(false) }

    val subtitle = HitoPlayer.subtitleText(
        state = state,
        buffering = buffering,
        retrying = retrying,
        notice = notice,
        current = currentTrack,
        sourceLabel = sourceLabel
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Raised)
    ) {
        MiniPlayerProgressBar(player = player)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(
                            onClick = onOpen,
                            onLongClick = if (routes != null && (routes.artists.isNotEmpty() || routes.album != null)) {
                                { menuExpanded = true }
                            } else {
                                null
                            },
                            onClickLabel = "Open now playing"
                        )
                        .semantics(mergeDescendants = true) {
                            contentDescription = "${currentTrack.title}, ${currentTrack.artist}. Open now playing"
                            if (notice != null) {
                                stateDescription = notice ?: ""
                            }
                        },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (reduceMotion) {
                        Cover(path = currentTrack.artworkPath, size = 44.dp)
                    } else {
                        Crossfade(
                            targetState = currentTrack.artworkPath,
                            animationSpec = tween(durationMillis = 200),
                            label = "mini_cover"
                        ) { path ->
                            Cover(path = path, size = 44.dp)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = currentTrack.title,
                            style = HitoTypography.body,
                            color = HitoColors.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (notice != null) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .border(1.5.dp, HitoColors.Warning, CircleShape)
                                )
                            }
                            Text(
                                text = subtitle,
                                style = HitoTypography.small,
                                color = if (notice == null) HitoColors.Soft else HitoColors.Warning,
                                maxLines = if (notice == null) 1 else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.size(0.dp))
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = HitoColors.Menu
                ) {
                    GoToMenuItems(
                        routes = routes,
                        onPickArtistMenu = {
                            menuExpanded = false
                            artistPickerExpanded = true
                        },
                        onGoTo = { route ->
                            menuExpanded = false
                            onGoTo(route)
                        }
                    )
                }

                DropdownMenu(
                    expanded = artistPickerExpanded,
                    onDismissRequest = { artistPickerExpanded = false },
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
                                artistPickerExpanded = false
                                onGoTo(artistRoute)
                            }
                        )
                    }
                }
            }

            PlayButton(
                player = player,
                size = 44.dp
            )

            PlayerIconButton(
                icon = "next",
                label = "Next track",
                size = 44.dp,
                glyph = 20.dp,
                color = HitoColors.Text,
                enabled = queueState.hasNext,
                onClick = { player.next() }
            )
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(player: HitoPlayer) {
    val position by player.positionSec.collectAsState()
    val duration by player.durationSec.collectAsState()
    val fraction = HitoPlayer.progressFraction(position, duration)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(HitoColors.Line)
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(HitoColors.Accent)
            )
        }
    }
}

@Composable
fun PlayButton(
    player: HitoPlayer,
    size: Dp,
    modifier: Modifier = Modifier,
    light: Boolean = false,
    glyph: Dp = 18.dp
) {
    val state by player.state.collectAsState()
    val buffering by player.buffering.collectAsState()
    val fill = if (light) HitoColors.Text else HitoColors.Accent
    val ink = if (light) HitoColors.Stage else HitoColors.OnAccent
    val label = when {
        buffering -> "Buffering, pause"
        state == HitoPlayer.State.Playing -> "Pause"
        state == HitoPlayer.State.Loading -> "Loading"
        else -> "Play"
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fill)
            .clickable(
                role = Role.Button,
                onClickLabel = label,
                onClick = { player.toggle() }
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        if (state == HitoPlayer.State.Loading || buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(glyph),
                color = ink,
                strokeWidth = 2.dp
            )
        } else {
            HitoIcon(
                name = if (state == HitoPlayer.State.Playing) "pause" else "play",
                size = glyph,
                tint = ink
            )
        }
    }
}

@Composable
internal fun PlayerIconButton(
    icon: String,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    glyph: Dp = 18.dp,
    color: Color = HitoColors.Text,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        HitoIcon(
            name = icon,
            size = glyph,
            tint = color
        )
    }
}

@Composable
internal fun GoToMenuItems(
    routes: PlayerRoutes?,
    onPickArtistMenu: () -> Unit,
    onGoTo: (PlayerRoute) -> Unit
) {
    val activeRoutes = routes ?: return
    if (activeRoutes.artists.size > 1) {
        DropdownMenuItem(
            text = {
                Text(
                    text = "Go to artist",
                    style = HitoTypography.body,
                    color = HitoColors.Text
                )
            },
            trailingIcon = {
                HitoIcon(
                    name = "chevron-right",
                    size = 16.dp,
                    tint = HitoColors.Quiet
                )
            },
            onClick = onPickArtistMenu
        )
    } else if (activeRoutes.artists.size == 1) {
        val artist = activeRoutes.artists.first()
        DropdownMenuItem(
            text = {
                Text(
                    text = "Go to artist",
                    style = HitoTypography.body,
                    color = HitoColors.Text
                )
            },
            onClick = { onGoTo(artist) }
        )
    }
    val album = activeRoutes.album
    if (album != null) {
        DropdownMenuItem(
            text = {
                Text(
                    text = "Go to album",
                    style = HitoTypography.body,
                    color = HitoColors.Text
                )
            },
            onClick = { onGoTo(album) }
        )
    }
}
