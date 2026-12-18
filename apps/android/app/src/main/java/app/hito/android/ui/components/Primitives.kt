package app.hito.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hito.android.R
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography

@Composable
fun HitoScreen(
    modifier: Modifier = Modifier,
    gap: Dp = 40.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            HitoLogo()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                content = content
            )
        }
    }
}

@Composable
fun HitoLogo(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(44.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Hito"
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Image(
            painter = painterResource(R.drawable.ic_hito_logo),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .width(87.dp)
                .height(19.dp)
        )
    }
}

@Composable
fun HitoHeading(
    title: String,
    modifier: Modifier = Modifier,
    address: String? = null
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = HitoTypography.title,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        if (address != null) {
            AddressLine(text = address)
        }
    }
}

@Composable
fun AddressLine(
    text: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(HitoColors.Soft)
        )
        Text(
            text = text,
            style = HitoTypography.small,
            color = HitoColors.Quiet
        )
    }
}

@Composable
fun FieldBox(
    label: String,
    focused: Boolean,
    modifier: Modifier = Modifier,
    hint: String? = null,
    field: @Composable RowScope.() -> Unit
) {
    val fieldShape: Shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = HitoTypography.smallMedium,
            color = HitoColors.Soft
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(fieldShape)
                .background(HitoColors.Field)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) HitoColors.Focus else HitoColors.Line,
                    shape = fieldShape
                )
                .padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = field
        )
        if (hint != null) {
            Text(
                text = hint,
                style = HitoTypography.small,
                color = HitoColors.Quiet
            )
        }
    }
}

@Composable
fun PasswordField(
    password: String,
    onPasswordChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    onSubmit: () -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }

    FieldBox(
        label = "Password",
        focused = focused,
        modifier = modifier,
        hint = hint
    ) {
        BasicTextField(
            value = password,
            onValueChange = onPasswordChange,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 44.dp)
                .padding(end = 12.dp)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = "Password" },
            textStyle = HitoTypography.body.copy(color = HitoColors.Text),
            singleLine = true,
            cursorBrush = SolidColor(HitoColors.Focus),
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go
            ),
            keyboardActions = KeyboardActions(onGo = { onSubmit() }),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    innerTextField()
                }
            }
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Show password",
                    onClick = { shown = !shown }
                )
                .semantics {
                    contentDescription = "Show password"
                    stateDescription = if (shown) "On" else "Off"
                },
            contentAlignment = Alignment.Center
        ) {
            HitoIcon(
                name = "eye",
                tint = HitoColors.Quiet
            )
        }
    }
}

@Composable
fun PrimaryButton(
    title: String,
    modifier: Modifier = Modifier,
    busyTitle: String? = null,
    busy: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .background(HitoColors.Accent)
            .clickable(
                enabled = enabled && !busy,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = HitoColors.OnAccent,
                strokeWidth = 2.dp
            )
        }
        Text(
            text = if (busy) (busyTitle ?: title) else title,
            style = HitoTypography.bodyStrong,
            color = HitoColors.OnAccent
        )
    }
}

@Composable
fun TextAction(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    color: Color = HitoColors.Focus,
    horizontalPadding: Dp = 0.dp,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            HitoIcon(name = icon, tint = color)
        }
        Text(
            text = title,
            style = HitoTypography.smallMedium,
            color = color
        )
    }
}

@Composable
fun AlertBanner(
    lines: List<String>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        lines.forEach { line ->
            Text(
                text = line,
                style = HitoTypography.body,
                color = HitoColors.Alert
            )
        }
    }
}

@DrawableRes
fun iconDrawableRes(name: String): Int = when (name) {
    "arrow-up" -> R.drawable.ic_arrow_up
    "book" -> R.drawable.ic_book
    "check" -> R.drawable.ic_check
    "chevron-down" -> R.drawable.ic_chevron_down
    "chevron-left" -> R.drawable.ic_chevron_left
    "chevron-right" -> R.drawable.ic_chevron_right
    "close" -> R.drawable.ic_close
    "discover" -> R.drawable.ic_discover
    "eye" -> R.drawable.ic_eye
    "filters" -> R.drawable.ic_filters
    "folder" -> R.drawable.ic_folder
    "heart-filled" -> R.drawable.ic_heart_filled
    "heart" -> R.drawable.ic_heart
    "home" -> R.drawable.ic_home
    "library" -> R.drawable.ic_library
    "link" -> R.drawable.ic_link
    "more-vertical" -> R.drawable.ic_more_vertical
    "more" -> R.drawable.ic_more
    "next" -> R.drawable.ic_next
    "note" -> R.drawable.ic_note
    "pause" -> R.drawable.ic_pause
    "person" -> R.drawable.ic_person
    "phone" -> R.drawable.ic_phone
    "play" -> R.drawable.ic_play
    "playlist" -> R.drawable.ic_playlist
    "plugins" -> R.drawable.ic_plugins
    "plus" -> R.drawable.ic_plus
    "podcast" -> R.drawable.ic_podcast
    "previous" -> R.drawable.ic_previous
    "repeat" -> R.drawable.ic_repeat
    "search" -> R.drawable.ic_search
    "server" -> R.drawable.ic_server
    "shuffle" -> R.drawable.ic_shuffle
    else -> R.drawable.ic_note
}

@Composable
fun HitoIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = LocalContentColor.current
) {
    Icon(
        painter = painterResource(iconDrawableRes(name)),
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size)
    )
}

@Composable
fun HitoIconButton(
    icon: String,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    glyph: Dp = 18.dp,
    color: Color = HitoColors.Text,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(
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
fun FallbackCover(
    modifier: Modifier = Modifier,
    size: Dp? = null,
    radius: Dp = 6.dp,
    mark: String = "note",
    round: Boolean = false
) {
    val shape: Shape = if (round) CircleShape else RoundedCornerShape(radius)
    val sizedModifier: Modifier = if (size != null) {
        modifier.size(size)
    } else {
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
    }
    val glyphSize: Dp = if (size != null) minOf(size * 0.44f, 44.dp) else 44.dp

    Box(
        modifier = sizedModifier
            .clip(shape)
            .background(HitoColors.Tile),
        contentAlignment = Alignment.Center
    ) {
        HitoIcon(
            name = mark,
            size = glyphSize,
            tint = HitoColors.CoverMark
        )
    }
}

enum class TrackAvailability {
    Ready,
    FromService,
    Unavailable
}

@Composable
fun AvailabilityDot(
    availability: TrackAvailability,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp
) {
    val baseModifier: Modifier = modifier.size(size)
    when (availability) {
        TrackAvailability.Ready -> {
            Box(
                modifier = baseModifier
                    .clip(CircleShape)
                    .background(HitoColors.Soft)
            )
        }
        TrackAvailability.FromService -> {
            Box(
                modifier = baseModifier.border(
                    width = 1.5.dp,
                    color = HitoColors.Focus,
                    shape = CircleShape
                )
            )
        }
        TrackAvailability.Unavailable -> {
            Box(
                modifier = baseModifier.border(
                    width = 1.5.dp,
                    color = HitoColors.Warning,
                    shape = CircleShape
                )
            )
        }
    }
}
