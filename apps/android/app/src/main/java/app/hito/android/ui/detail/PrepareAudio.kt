package app.hito.android.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.settings.PluginTrouble
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.playback.SourcePreparation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun PrepareAudio(
    recording: String,
    source: String,
    onPrepared: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    var status by remember(recording, source) { mutableStateOf<SourcePreparation.Status?>(null) }
    var requesting by remember(recording, source) { mutableStateOf(false) }
    var problem by remember(recording, source) { mutableStateOf<String?>(null) }
    var watching by remember(recording, source) { mutableStateOf<Job?>(null) }
    var stalled by remember(recording, source) { mutableStateOf(false) }

    fun watch() {
        val currentApi = api ?: return
        watching?.cancel()
        watching = scope.launch {
            var misses = 0
            while (isActive) {
                try {
                    val latest = SourcePreparation(api = currentApi).status(recording, source = source)
                    misses = 0
                    problem = null
                    if (latest != null) {
                        status = latest
                        if (latest.ready) {
                            onPrepared()
                        }
                        if (latest.finished) return@launch
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    misses += 1
                    model.handle(error)
                    if (misses >= 3) {
                        problem = "Hito lost track of this preparation. It may still finish on the server."
                        stalled = true
                        return@launch
                    }
                }
                delay(2000L)
            }
        }
    }

    fun start() {
        val currentApi = api ?: return
        scope.launch {
            requesting = true
            try {
                SourcePreparation(api = currentApi).start(recording, source = source)
                problem = null
                watch()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                problem = PluginTrouble.message(error, "The music service didn't take the request. Try again.")
            } finally {
                requesting = false
            }
        }
    }

    LaunchedEffect(recording, source, api) {
        val currentApi = api ?: return@LaunchedEffect
        val initial = try {
            SourcePreparation(api = currentApi).status(recording, source = source)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        status = initial
        if (initial?.finished == false) {
            watch()
        }
    }

    DisposableEffect(recording, source) {
        onDispose {
            watching?.cancel()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val currentStatus = status
        if (requesting) {
            Text(
                text = "Requesting audio preparation…",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        } else if (currentStatus != null) {
            Text(
                text = currentStatus.message,
                style = HitoTypography.small,
                color = if (currentStatus.finished && !currentStatus.ready) HitoColors.Warning else HitoColors.Soft
            )
            val percent = currentStatus.percent
            if (percent != null) {
                LinearProgressIndicator(
                    progress = { (percent.toFloat() / 100f).coerceIn(0f, 1f) },
                    color = HitoColors.Focus,
                    trackColor = HitoColors.Rest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Audio preparation progress, $percent%"
                        }
                )
            }
            val eta = currentStatus.eta
            if (eta != null) {
                Text(
                    text = eta,
                    style = HitoTypography.caption,
                    color = HitoColors.Quiet
                )
            }
            val reason = currentStatus.reason
            if (reason != null) {
                Text(
                    text = reason,
                    style = HitoTypography.small,
                    color = HitoColors.Warning
                )
            }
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
        if (stalled) {
            TextAction(title = "Check again") {
                stalled = false
                problem = null
                watch()
            }
        }
        if (!requesting && (currentStatus == null || (currentStatus.finished && !currentStatus.ready))) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .clickable(role = Role.Button) { start() },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (currentStatus == null) "Prepare audio" else "Retry preparation request",
                    style = HitoTypography.smallStrong,
                    color = HitoColors.Focus
                )
            }
        }
    }
}
