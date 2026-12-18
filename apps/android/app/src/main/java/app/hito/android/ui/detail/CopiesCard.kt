package app.hito.android.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.copies.RecordingCopies
import app.hito.kit.library.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun CopiesCard(
    track: Track,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    var copies by remember(track.id) { mutableStateOf<List<RecordingCopies.Copy>>(emptyList()) }
    var separating by remember(track.id) { mutableStateOf<String?>(null) }
    var problem by remember(track.id) { mutableStateOf<String?>(null) }

    suspend fun load() {
        val currentApi = api ?: return
        copies = try {
            RecordingCopies(api = currentApi).load(track.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun separate(copyId: String) {
        val currentApi = api ?: return
        scope.launch {
            separating = copyId
            try {
                RecordingCopies(api = currentApi).separate(copyId)
                problem = null
                load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                problem = "The copies weren't separated. Try again."
            } finally {
                separating = null
            }
        }
    }

    LaunchedEffect(track.id, api) {
        load()
    }

    if (copies.isNotEmpty() || problem != null) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HitoColors.Field)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Copies of this song",
                style = HitoTypography.section,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            if (copies.isNotEmpty()) {
                Text(
                    text = "Hito can prove these are the same song, so your lists show one card. Every copy keeps its own audio, likes and playlists.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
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
            copies.forEach { copy ->
                Column(
                    modifier = Modifier.padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = copy.title,
                        style = if (copy.id == track.id) HitoTypography.bodyStrong else HitoTypography.body,
                        color = HitoColors.Text
                    )
                    Text(
                        text = copy.line,
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                    Text(
                        text = "${copy.audio} · ${copy.proof}",
                        style = HitoTypography.caption,
                        color = if (copy.available) HitoColors.Soft else HitoColors.Warning
                    )
                    copy.sources.forEach { source ->
                        Text(
                            text = source,
                            style = HitoTypography.caption,
                            color = HitoColors.Quiet
                        )
                    }
                    if (copy.canSeparate) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .border(1.dp, HitoColors.Line, CircleShape)
                                .clickable(enabled = separating == null, role = Role.Button) {
                                    separate(copy.id)
                                }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (separating == copy.id) "Separating…" else "These are different songs",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.Text
                            )
                        }
                    }
                }
            }
        }
    }
}
