package app.hito.android.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.Cover
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.HitoIconButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.library.RecentSearches

data class RecentPlay(val starting: String? = null, val problem: String? = null)

fun LazyListScope.recentSearches(
    recent: RecentSearches,
    play: RecentPlay,
    currentTrack: String?,
    onChoose: (RecentSearches.Item) -> Unit,
    onForget: (RecentSearches.Item) -> Unit,
    onClear: () -> Unit
) {
    if (play.problem != null) {
        item(key = "recent_problem") {
            Text(
                text = play.problem,
                style = HitoTypography.small,
                color = HitoColors.Alert,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
    if (recent.items.isEmpty()) {
        item(key = "empty_prompt") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Search your library and connected services",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.Text
                )
                Text(
                    text = "Find an artist, album or track.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }
        }
        return
    }
    item(key = "recent_heading") {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Recent searches",
                style = HitoTypography.heading,
                color = HitoColors.Text,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            TextAction(title = "Clear all", onClick = onClear)
        }
    }
    items(recent.items, key = { "recent_${it.id}" }) { item ->
        RecentSearchRow(
            item = item,
            starting = play.starting == item.id,
            isCurrent = item.kind == RecentSearches.Item.Kind.TRACK && item.target == currentTrack,
            onChoose = { onChoose(item) },
            onForget = { onForget(item) }
        )
    }
}

@Composable
private fun RecentSearchRow(
    item: RecentSearches.Item,
    starting: Boolean,
    isCurrent: Boolean,
    onChoose: () -> Unit,
    onForget: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (item.route == null) "Play" else "Open",
                    onClick = onChoose
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val path = item.artworkPath
            if (path != null) {
                Cover(path = path, size = 44.dp)
            } else {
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
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = HitoTypography.body,
                    color = if (isCurrent) HitoColors.Focus else HitoColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.detail,
                    style = HitoTypography.small,
                    color = HitoColors.Quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (starting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = HitoColors.Soft,
                    strokeWidth = 2.dp
                )
            }
        }
        HitoIconButton(
            icon = "close",
            label = "Remove ${item.title} from recent searches",
            color = HitoColors.Quiet,
            onClick = onForget
        )
    }
}
