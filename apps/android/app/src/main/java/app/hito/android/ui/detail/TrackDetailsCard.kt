package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.catalog.TrackMetadata
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TrackDetailsCard(
    track: Track,
    details: TrackMetadata.Details?,
    onDetailsChange: (TrackMetadata.Details?) -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    var problem by remember(track.id) { mutableStateOf<String?>(null) }

    suspend fun load() {
        val sync = model.accountSync ?: return
        try {
            onDetailsChange(TrackMetadata(api = sync.api, device = sync.device).load(track.id))
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "Track details couldn't load. Pull to try again."
        }
    }

    suspend fun save(field: TrackMetadata.Field, personal: String?): String? {
        val sync = model.accountSync ?: return null
        return try {
            TrackMetadata(api = sync.api, device = sync.device).save(track.id, field = field, personal = personal)
            load()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            "The change wasn't saved. Try again."
        }
    }

    LaunchedEffect(track.id, api) {
        load()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HitoColors.Field)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Your track details",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = "Changes apply to your account across this recording's albums and playlists.",
            style = HitoTypography.small,
            color = HitoColors.Soft
        )
        if (details != null) {
            MetadataFieldEditor(
                field = TrackMetadata.Field.TITLE,
                label = "Track title",
                value = details.title,
                onSave = { save(TrackMetadata.Field.TITLE, it) }
            )
            MetadataFieldEditor(
                field = TrackMetadata.Field.ARTIST,
                label = "Track artist",
                value = details.artist,
                onSave = { save(TrackMetadata.Field.ARTIST, it) }
            )
            val credits = details.credits
            if (credits != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Credits",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet
                    )
                    Text(
                        text = credits,
                        style = HitoTypography.small,
                        color = HitoColors.Text
                    )
                }
            }
            if (details.facts.isNotEmpty()) {
                Text(
                    text = details.facts.joinToString(" · "),
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
            val musicBrainz = details.musicBrainz
            if (musicBrainz != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "MusicBrainz recording",
                        style = HitoTypography.label,
                        color = HitoColors.Quiet
                    )
                    SelectionContainer {
                        Text(
                            text = musicBrainz,
                            style = HitoTypography.caption,
                            color = HitoColors.Soft
                        )
                    }
                }
            }
        } else if (problem == null) {
            CircularProgressIndicator(color = HitoColors.Soft)
        }
        val currentProblem = problem
        if (currentProblem != null) {
            Text(
                text = currentProblem,
                style = HitoTypography.small,
                color = HitoColors.Warning,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

@Composable
private fun MetadataFieldEditor(
    field: TrackMetadata.Field,
    label: String,
    value: TrackMetadata.Value,
    onSave: suspend (String?) -> String?
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(value.value) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(value) {
        draft = value.value
    }

    fun commit(personal: String?) {
        scope.launch {
            saving = true
            try {
                problem = onSave(personal)
            } finally {
                saving = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = HitoTypography.label,
            color = HitoColors.Quiet
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HitoColors.Raised)
                .then(
                    if (focused) {
                        Modifier.border(1.5.dp, HitoColors.Focus, RoundedCornerShape(10.dp))
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                enabled = !saving,
                singleLine = true,
                textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                cursorBrush = SolidColor(HitoColors.Focus),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = label }
            )
            if (draft.isEmpty()) {
                Text(
                    text = label,
                    style = HitoTypography.body,
                    color = HitoColors.Quiet
                )
            }
        }
        Text(
            text = value.note(field.rawValue),
            style = HitoTypography.caption,
            color = HitoColors.Quiet
        )
        val currentProblem = problem
        if (currentProblem != null) {
            Text(
                text = currentProblem,
                style = HitoTypography.small,
                color = HitoColors.Warning,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (value.personal != null) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .border(1.dp, HitoColors.Line, CircleShape)
                        .clickable(enabled = !saving, role = Role.Button) {
                            commit(null)
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Use source ${field.rawValue}",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Text
                    )
                }
            }
            val trimmed = draft.trim()
            val canSave = !saving && trimmed.isNotEmpty() && trimmed != value.personal && trimmed != value.value
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .alpha(if (canSave) 1f else 0.4f)
                    .clip(CircleShape)
                    .background(HitoColors.Accent)
                    .clickable(enabled = canSave, role = Role.Button) {
                        commit(trimmed)
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (saving) "Saving…" else "Save personal ${field.rawValue}",
                    style = HitoTypography.smallStrong,
                    color = HitoColors.OnAccent
                )
            }
        }
    }
}
