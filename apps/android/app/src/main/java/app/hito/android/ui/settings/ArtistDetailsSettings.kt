package app.hito.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.plugins.MetadataProviders
import app.hito.kit.plugins.PluginConnection
import app.hito.kit.plugins.Plugins
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun ArtistDetailsSettings(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var saved by remember { mutableStateOf<MetadataProviders.Preferences?>(null) }
    var draft by remember { mutableStateOf<MetadataProviders.Preferences?>(null) }
    var connections by remember { mutableStateOf<List<PluginConnection>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<MetadataProviders.Provider?>(null) }
    var addMenuExpanded by remember { mutableStateOf(false) }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            val (loaded, state) = coroutineScope {
                val preferences = async { MetadataProviders(currentApi).load() }
                val plugins = async { Plugins(currentApi).load() }
                preferences.await() to plugins.await()
            }
            saved = loaded
            draft = loaded
            connections = state.connections
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            problem = "Metadata preferences didn't load."
        }
    }

    suspend fun save(next: MetadataProviders.Preferences) {
        val currentApi = api ?: return
        saving = true
        try {
            val stored = MetadataProviders(currentApi).save(next)
            saved = stored
            draft = stored
            note = "Metadata preferences saved."
            problem = null
        } catch (error: CancellationException) {
            throw error
        } catch (_: MetadataProviders.Problem.Changed) {
            note = null
            problem = "These preferences changed somewhere else. Here are the latest."
            load()
        } catch (_: Exception) {
            note = null
            problem = "Metadata preferences weren't saved. Try again."
        } finally {
            saving = false
        }
    }

    LaunchedEffect(api) {
        load()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Artist details",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = "File tags and your own edits are always kept.",
            style = HitoTypography.small,
            color = HitoColors.Quiet
        )

        val currentDraft = draft
        if (currentDraft != null) {
            SettingRow(
                title = "Use metadata providers",
                detail = "Fills in artist profiles from the providers below, in this order.",
                divided = true
            ) {
                SettingSwitch(
                    checked = currentDraft.enabled,
                    label = "Use metadata providers",
                    onCheckedChange = { on ->
                        draft = currentDraft.copy(enabled = on)
                    }
                )
            }

            if (currentDraft.providers.isEmpty()) {
                Text(
                    text = "No metadata providers selected.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            currentDraft.providers.forEachIndexed { index, provider ->
                var menuOpen by remember(provider) { mutableStateOf(false) }
                val providerLabel = provider.label(connections)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (currentDraft.enabled) 1f else 0.5f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = HitoTypography.smallStrong.tnum(),
                            color = HitoColors.Quiet,
                            modifier = Modifier.width(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = providerLabel,
                                style = HitoTypography.bodyMedium,
                                color = HitoColors.Text
                            )
                            Text(
                                text = provider.detail(connections),
                                style = HitoTypography.small,
                                color = HitoColors.Quiet
                            )
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Options for $providerLabel",
                                        onClick = { menuOpen = true }
                                    )
                                    .semantics {
                                        contentDescription = "Options for $providerLabel"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                HitoIcon(name = "more-vertical", tint = HitoColors.Quiet)
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                modifier = Modifier.background(HitoColors.Menu)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Move earlier", style = HitoTypography.small, color = HitoColors.Text) },
                                    enabled = index > 0,
                                    onClick = {
                                        menuOpen = false
                                        val updated = currentDraft.copy()
                                        updated.move(provider, byOffset = -1)
                                        draft = updated
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move later", style = HitoTypography.small, color = HitoColors.Text) },
                                    enabled = index < currentDraft.providers.size - 1,
                                    onClick = {
                                        menuOpen = false
                                        val updated = currentDraft.copy()
                                        updated.move(provider, byOffset = 1)
                                        draft = updated
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Remove", style = HitoTypography.small, color = HitoColors.Danger) },
                                    onClick = {
                                        menuOpen = false
                                        removing = provider
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
                }
            }

            val available = currentDraft.available(connections)
            if (available.isEmpty()) {
                Text(
                    text = "Every available metadata provider is in use.",
                    style = HitoTypography.small,
                    color = HitoColors.Soft,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else if (currentDraft.canAdd) {
                Box {
                    Text(
                        text = "Add a metadata provider",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Focus,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable(role = Role.Button, onClick = { addMenuExpanded = true })
                            .padding(vertical = 10.dp)
                    )
                    DropdownMenu(
                        expanded = addMenuExpanded,
                        onDismissRequest = { addMenuExpanded = false },
                        modifier = Modifier.background(HitoColors.Menu)
                    ) {
                        available.forEach { provider ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = provider.label(connections),
                                        style = HitoTypography.small,
                                        color = HitoColors.Text
                                    )
                                },
                                onClick = {
                                    addMenuExpanded = false
                                    draft = currentDraft.copy(providers = currentDraft.providers + provider)
                                }
                            )
                        }
                    }
                }
            }

            if (currentDraft != saved) {
                Spacer(modifier = Modifier.height(2.dp))
                PrimaryButton(
                    title = "Save metadata preferences",
                    busyTitle = "Saving metadata preferences…",
                    busy = saving,
                    enabled = !saving && (!currentDraft.enabled || currentDraft.providers.isNotEmpty()),
                    onClick = {
                        scope.launch { save(currentDraft) }
                    }
                )
            }

            val currentNote = note
            if (currentNote != null) {
                Text(
                    text = currentNote,
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }
        } else if (problem == null) {
            Text(
                text = "Loading metadata preferences…",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
        }

        val currentProblem = problem
        if (currentProblem != null) {
            Text(
                text = currentProblem,
                style = HitoTypography.small,
                color = HitoColors.Alert
            )
            TextAction(title = "Reload metadata preferences") {
                scope.launch { load() }
            }
        }
    }

    val targetToRemove = removing
    if (targetToRemove != null) {
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Remove ${targetToRemove.label(connections)}?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "It stops being asked for artist profiles once you save. You can add it again later.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val currentDraft = draft
                        if (currentDraft != null) {
                            draft = currentDraft.copy(
                                providers = currentDraft.providers.filterNot { it == targetToRemove }
                            )
                        }
                        removing = null
                    }
                ) {
                    Text("Remove", color = HitoColors.Danger, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }
}
