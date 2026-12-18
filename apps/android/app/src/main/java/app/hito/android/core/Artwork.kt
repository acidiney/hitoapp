package app.hito.android.core

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hito.android.ui.components.AvailabilityDot
import app.hito.android.ui.components.FallbackCover
import app.hito.android.ui.components.TrackAvailability
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.api.QueryParam
import app.hito.kit.library.Track
import app.hito.kit.media.ArtworkRetrieval
import app.hito.kit.profile.Profile
import app.hito.kit.session.User
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun Cover(
    path: List<String>,
    modifier: Modifier = Modifier,
    size: Dp? = null,
    radius: Dp = 6.dp,
    mark: String = "note",
    round: Boolean = false
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val cache by model.artworkCache.collectAsState()
    val retries by model.artworkRetries.collectAsState()
    val sessionID by model.artworkSessionID.collectAsState()
    val revisions by retries.revisions.collectAsState()
    val subject = remember(path) { ArtworkRetrieval.Subject.fromPath(path) }
    val revision = subject?.let { revisions[it] ?: 0 } ?: 0
    var bitmap by remember(path, revision, sessionID) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(path, revision, sessionID, api, cache, retries) {
        bitmap = null
        val currentApi = api ?: return@LaunchedEffect
        val request = currentApi.request(path)
        val cached = cache.image(request)
        if (cache.isRetired) return@LaunchedEffect
        bitmap = cached
        if (cached == null && subject != null && retries.fetched(subject, currentApi) && !cache.isRetired) {
            cache.forget(request)
            val fetched = cache.image(request)
            if (!cache.isRetired) {
                bitmap = fetched
            }
        }
    }

    val shape: Shape = if (round) CircleShape else RoundedCornerShape(radius)
    val sizedModifier: Modifier = if (size != null) {
        modifier.size(size)
    } else {
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
    }

    Box(
        modifier = sizedModifier
            .clip(shape)
            .clearAndSetSemantics {}
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            FallbackCover(
                size = size,
                radius = radius,
                mark = mark,
                round = round
            )
        }
    }
}

@Composable
fun AccountPicture(
    id: String,
    name: String,
    version: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    fill: Color = HitoColors.Avatar,
    font: TextStyle = HitoTypography.bodyBold,
    ink: Color = HitoColors.Text
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val cache by model.artworkCache.collectAsState()
    val sessionID by model.artworkSessionID.collectAsState()
    var bitmap by remember(id, version, sessionID) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(id, version, sessionID, api, cache) {
        bitmap = null
        val currentVersion = version ?: return@LaunchedEffect
        val currentApi = api ?: return@LaunchedEffect
        val request = currentApi.request(
            Profile.photoPath(id),
            query = listOf(QueryParam("v", currentVersion))
        )
        val loaded = cache.image(request)
        if (!cache.isRetired) {
            bitmap = loaded
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fill)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = name.take(1).uppercase(Locale.US),
                style = font,
                color = ink
            )
        }
    }
}

@Composable
fun AccountPicture(
    user: User,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    fill: Color = HitoColors.Avatar,
    font: TextStyle = HitoTypography.bodyBold,
    ink: Color = HitoColors.Text
) {
    AccountPicture(
        id = user.id,
        name = user.displayName ?: user.username,
        version = user.avatarVersion,
        modifier = modifier,
        size = size,
        fill = fill,
        font = font,
        ink = ink
    )
}

@Composable
fun StatusDot(
    track: Track,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp
) {
    val availability = when {
        track.available -> TrackAvailability.Ready
        track.playsFromServices -> TrackAvailability.FromService
        else -> TrackAvailability.Unavailable
    }
    AvailabilityDot(
        availability = availability,
        modifier = modifier,
        size = size
    )
}

val Track.stateLabel: String
    get() = when {
        available -> "Ready"
        playsFromServices -> "From a service"
        else -> "No source"
    }

val Track.stateColor: Color
    get() = when {
        available -> HitoColors.Quiet
        playsFromServices -> HitoColors.Focus
        else -> HitoColors.Warning
    }

val Track.clock: String
    get() = formatDurationClock(durationMs)

fun formatDurationLong(durationMs: Int): String {
    val minutes = max(0, durationMs / 60_000)
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}

fun formatDurationClock(durationMs: Int): String =
    formatDurationClock(durationMs.toDouble() / 1000.0)

fun formatDurationClock(seconds: Double): String {
    val total = if (seconds.isFinite() && seconds > 0.0) seconds.toInt() else 0
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val rest = total % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, rest)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, rest)
    }
}

@Composable
fun LibraryRow(
    track: Track,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    showsTime: Boolean = true,
    gap: Dp = 8.dp,
    dimsUnavailable: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(path = track.artworkPath, size = 44.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = HitoTypography.body,
                color = when {
                    isCurrent -> HitoColors.Focus
                    dimsUnavailable && !track.available -> HitoColors.Soft
                    else -> HitoColors.Text
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusDot(track = track)
                Text(
                    text = track.stateLabel,
                    style = HitoTypography.small,
                    color = track.stateColor,
                    maxLines = 1
                )
                Text(
                    text = "· ${track.artist}",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
        Spacer(modifier = Modifier.size(4.dp))
        if (showsTime) {
            Text(
                text = track.clock,
                style = HitoTypography.small.tnum(),
                color = HitoColors.Quiet,
                modifier = Modifier.padding(end = 12.dp)
            )
        }
    }
}

@Composable
fun SearchRow(
    track: Track,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(path = track.artworkPath, size = 44.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = HitoTypography.body,
                color = when {
                    isCurrent -> HitoColors.Focus
                    track.available -> HitoColors.Text
                    else -> HitoColors.Soft
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusDot(track = track)
                Text(
                    text = track.stateLabel,
                    style = HitoTypography.small,
                    color = if (track.available) HitoColors.Quiet else track.stateColor,
                    maxLines = 1
                )
                Text(
                    text = "· ${track.clock}",
                    style = HitoTypography.small.tnum(),
                    color = HitoColors.Quiet,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun AlbumTrackRow(
    track: Track,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = track.title,
            style = HitoTypography.body,
            color = when {
                isCurrent -> HitoColors.Focus
                track.available -> HitoColors.Text
                else -> HitoColors.Soft
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusDot(track = track, size = 9.dp)
            Text(
                text = "${track.stateLabel} · ",
                style = HitoTypography.small,
                color = if (track.available) HitoColors.Quiet else track.stateColor,
                maxLines = 1
            )
            Text(
                text = track.artist,
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}
