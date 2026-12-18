package app.hito.android.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.copies.SavedCopies
import app.hito.kit.copies.SavedCopy
import app.hito.kit.library.Track
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun SavedCopyCard(
    track: Track,
    modifier: Modifier = Modifier,
    containerColor: Color = HitoColors.Field
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    var copy by remember(track.id) { mutableStateOf<SavedCopy?>(null) }
    var copyBusy by remember(track.id) { mutableStateOf(false) }
    var copyProblem by remember(track.id) { mutableStateOf<String?>(null) }
    var copyRequest by remember(track.id) { mutableStateOf(UUID.randomUUID()) }

    suspend fun followCopy() {
        val currentApi = api ?: return
        val copies = SavedCopies(api = currentApi)
        var misses = 0
        while (kotlin.coroutines.coroutineContext.isActive) {
            try {
                copy = copies.status(track.id)
                misses = 0
                copyProblem = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                misses += 1
                model.handle(error)
                if (misses >= 3 || copy?.transferring != true) {
                    copyProblem = "Hito can't check this copy right now. Pull to refresh or open the track again."
                    return
                }
            }
            if (copy?.transferring != true) return
            delay(2000L)
        }
    }

    fun saveCopy() {
        val currentApi = api ?: return
        scope.launch {
            copyBusy = true
            copyProblem = null
            try {
                SavedCopies(api = currentApi).save(track.id, request = copyRequest)
                copyRequest = UUID.randomUUID()
                followCopy()
            } catch (error: CancellationException) {
                throw error
            } catch (refused: SavedCopies.Refused) {
                copyRequest = UUID.randomUUID()
                copyProblem = refused.reason
            } catch (error: Exception) {
                copyProblem = "The copy didn't start. Try again."
                model.handle(error)
            } finally {
                copyBusy = false
            }
        }
    }

    fun removeCopy() {
        val currentApi = api ?: return
        val intent = copy?.intentId ?: return
        scope.launch {
            copyBusy = true
            copyProblem = null
            try {
                SavedCopies(api = currentApi).remove(intent)
                copy = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                copyProblem = "The copy is still there. Try again."
                model.handle(error)
            } finally {
                copyBusy = false
            }
        }
    }

    LaunchedEffect(track.id, api) {
        followCopy()
    }

    val currentCopy = copy
    val actionTitle = when {
        currentCopy == null -> "Save"
        currentCopy.transferring -> "Cancel"
        else -> "Remove"
    }
    val actionDescription = when {
        currentCopy == null -> "Save a copy on your server"
        currentCopy.transferring -> "Cancel saving the copy"
        else -> "Remove the saved copy"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (currentCopy?.state == SavedCopy.State.READY) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Text)
                )
            } else {
                val strokeColor = if (currentCopy?.state == SavedCopy.State.FAILED) HitoColors.Warning else HitoColors.Soft
                val dashed = currentCopy?.transferring == true
                Canvas(modifier = Modifier.size(10.dp)) {
                    drawCircle(
                        color = strokeColor,
                        style = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = if (dashed) {
                                PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()), 0f)
                            } else {
                                null
                            }
                        )
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Saved copy",
                    style = HitoTypography.bodyBold,
                    color = HitoColors.Text
                )
                Text(
                    text = currentCopy?.summary ?: "Save a copy on your server to listen when the music service can't play it.",
                    style = HitoTypography.small,
                    color = if (currentCopy?.state == SavedCopy.State.FAILED) HitoColors.Warning else HitoColors.Soft
                )
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .alpha(if (copyBusy) 0.5f else 1f)
                    .clip(CircleShape)
                    .background(if (currentCopy == null) HitoColors.Text else Color.Transparent)
                    .then(
                        if (currentCopy == null) {
                            Modifier
                        } else {
                            Modifier.border(1.dp, HitoColors.Text.copy(alpha = 0.4f), CircleShape)
                        }
                    )
                    .clickable(enabled = !copyBusy, role = Role.Button) {
                        if (currentCopy == null) saveCopy() else removeCopy()
                    }
                    .semantics { contentDescription = actionDescription }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionTitle,
                    style = HitoTypography.smallMedium,
                    color = if (currentCopy == null) HitoColors.Stage else HitoColors.Text
                )
            }
        }
        if (currentCopy != null && currentCopy.transferring) {
            val progress = currentCopy.progress
            if (progress != null) {
                val pct = (progress * 100.0).roundToInt().coerceIn(0, 100)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Saving the copy, $pct percent"
                        },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(HitoColors.Text.copy(alpha = 0.2f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.toFloat().coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(HitoColors.Text)
                        )
                    }
                    Text(
                        text = "$pct%",
                        style = HitoTypography.caption.tnum(),
                        color = HitoColors.Text
                    )
                }
            } else {
                LinearProgressIndicator(
                    color = HitoColors.Text,
                    trackColor = HitoColors.Text.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                text = "Plays from the copy next time.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }
        val currentProblem = copyProblem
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
