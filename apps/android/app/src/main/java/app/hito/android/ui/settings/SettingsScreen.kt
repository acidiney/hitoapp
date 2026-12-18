package app.hito.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.hito.android.core.AccountPicture
import app.hito.android.core.AppModel
import app.hito.android.core.HitoRoute
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalNavigator
import app.hito.android.core.SettingsPage
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.onboarding.PrivacyPolicyScreen
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.HitoAPI
import app.hito.kit.profile.Privacy
import app.hito.kit.profile.PrivacySettings
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class SettingsSectionItem(
    val page: SettingsPage,
    val title: String,
    val detail: String
)

private data class LockChange(
    val id: String = UUID.randomUUID().toString(),
    val pin: Boolean,
    val idleMinutes: Int,
    val remove: Boolean = false
)

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val step by model.step.collectAsState()

    var search by remember { mutableStateOf("") }
    var showingPrivacyPolicy by remember { mutableStateOf(false) }

    val signedInUser = (step as? AppModel.Step.SignedIn)?.user
    val admin = signedInUser?.admin == true

    val sections = remember(admin) {
        buildList {
            add(SettingsSectionItem(SettingsPage.Profile, "Profile", "Name, photo, password, devices"))
            add(SettingsSectionItem(SettingsPage.Privacy, "Privacy & lock", "PIN, history, what Hito sends out"))
            add(
                SettingsSectionItem(
                    SettingsPage.Music,
                    "Music",
                    if (admin) "Folders and libraries" else "Libraries you can listen to"
                )
            )
            add(SettingsSectionItem(SettingsPage.Playback, "Playback", "Source order, streaming quality"))
            if (admin) {
                add(SettingsSectionItem(SettingsPage.Accounts, "Accounts", "People on this server"))
            }
            add(SettingsSectionItem(SettingsPage.About, "About", "Version, support and help"))
        }
    }

    val shown = remember(sections, search) {
        if (search.isEmpty()) {
            sections
        } else {
            sections.filter {
                "${it.title} ${it.detail}".contains(search, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Settings",
            style = HitoTypography.title,
            color = HitoColors.Text,
            modifier = Modifier.semantics { heading() }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clip(CircleShape)
                .background(HitoColors.Field)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HitoIcon(name = "search", tint = HitoColors.Quiet)
            BasicTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .semantics { contentDescription = "Search settings" },
                textStyle = HitoTypography.small.copy(color = HitoColors.Text),
                singleLine = true,
                cursorBrush = SolidColor(HitoColors.Focus),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (search.isEmpty()) {
                            Text(
                                text = "Search settings",
                                style = HitoTypography.small,
                                color = HitoColors.Missing
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }

        if (signedInUser != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 72.dp)
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AccountPicture(
                    user = signedInUser,
                    size = 48.dp,
                    fill = HitoColors.Tile,
                    font = HitoTypography.avatarLetter,
                    ink = HitoColors.Soft
                )
                Column {
                    Text(
                        text = signedInUser.displayName ?: signedInUser.username,
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.Text
                    )
                    Text(
                        text = "${signedInUser.username} · ${if (signedInUser.admin) "Administrator" else "Member"}",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                shown.forEach { section ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .clickable(
                                    role = Role.Button,
                                    onClick = { navigator.navigate(HitoRoute.Settings(section.page)) }
                                )
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = section.title,
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text
                                )
                                Text(
                                    text = section.detail,
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                            }
                            HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
                        }
                        HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
                    }
                }
                if (shown.isEmpty()) {
                    Text(
                        text = "No setting matches “$search”.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clickable(
                    role = Role.Button,
                    onClick = { showingPrivacyPolicy = true }
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Privacy policy",
                style = HitoTypography.bodyMedium,
                color = HitoColors.Text
            )
            HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
        }
    }

    if (showingPrivacyPolicy) {
        PrivacyPolicyScreen(onDismiss = { showingPrivacyPolicy = false })
    }
}

@Composable
fun PrivacyScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var settings by remember { mutableStateOf<PrivacySettings?>(null) }
    var failed by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var lockChange by remember { mutableStateOf<LockChange?>(null) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var idleMenuExpanded by remember { mutableStateOf(false) }

    suspend fun load() {
        val currentApi = api ?: return
        failed = false
        try {
            settings = Privacy(currentApi).load()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
        }
    }

    suspend fun save(change: suspend (Privacy) -> Unit) {
        val currentApi = api ?: return
        problem = null
        notice = null
        try {
            change(Privacy(currentApi))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "This didn't save. Check your connection and try again."
            model.handle(error)
        }
    }

    suspend fun lockNow() {
        val currentApi = api ?: return
        try {
            if (!Privacy(currentApi).lockNow()) return
            player?.stop()
            model.checkLock()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Hito didn't lock. Try again."
            model.handle(error)
        }
    }

    LaunchedEffect(api) {
        if (settings == null) {
            load()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        val loaded = settings
        if (loaded != null) {
            SettingsGroup(title = "Screen lock") {
                SettingRow(
                    title = "PIN",
                    detail = if (loaded.pinEnabled) "On" else "Off",
                    divided = true
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (loaded.pinEnabled) {
                            TextAction(
                                title = "Remove",
                                color = HitoColors.Danger,
                                horizontalPadding = 8.dp
                            ) {
                                lockChange = LockChange(
                                    pin = false,
                                    idleMinutes = loaded.idleMinutes,
                                    remove = true
                                )
                            }
                        }
                        OutlineButton(title = if (loaded.pinEnabled) "Change" else "Set a PIN") {
                            lockChange = LockChange(
                                pin = true,
                                idleMinutes = if (loaded.idleMinutes == 0) 15 else loaded.idleMinutes
                            )
                        }
                    }
                }

                SettingRow(
                    title = "Lock when idle",
                    detail = if (loaded.pinEnabled) null else "Set a PIN first.",
                    divided = loaded.pinEnabled
                ) {
                    Box {
                        val currentLabel = idleLabel(loaded.idleMinutes)
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .border(1.dp, HitoColors.Line, CircleShape)
                                .alpha(if (loaded.pinEnabled) 1f else 0.45f)
                                .clickable(
                                    enabled = loaded.pinEnabled,
                                    role = Role.Button,
                                    onClick = { idleMenuExpanded = true }
                                )
                                .semantics {
                                    contentDescription = "Lock when idle: $currentLabel"
                                }
                                .padding(start = 16.dp, end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = currentLabel,
                                style = HitoTypography.smallMedium,
                                color = HitoColors.Text
                            )
                            HitoIcon(name = "chevron-down", size = 14.dp, tint = HitoColors.Text)
                        }
                        DropdownMenu(
                            expanded = idleMenuExpanded,
                            onDismissRequest = { idleMenuExpanded = false },
                            modifier = Modifier.background(HitoColors.Menu)
                        ) {
                            Privacy.IDLE_CHOICES.forEach { minutes ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = idleLabel(minutes),
                                            style = HitoTypography.small,
                                            color = HitoColors.Text
                                        )
                                    },
                                    onClick = {
                                        idleMenuExpanded = false
                                        if (minutes != loaded.idleMinutes) {
                                            lockChange = LockChange(pin = false, idleMinutes = minutes)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (loaded.pinEnabled) {
                    SettingRow(
                        title = "Lock now",
                        detail = "Stops the music and asks for your PIN."
                    ) {
                        OutlineButton(title = "Lock now") {
                            scope.launch { lockNow() }
                        }
                    }
                }
            }

            SettingsGroup(title = "Listening history") {
                SettingRow(
                    title = "Save listening history",
                    detail = "History and Recently played need it.",
                    divided = true
                ) {
                    SettingSwitch(
                        checked = loaded.history,
                        label = "Save listening history",
                        onCheckedChange = { on ->
                            save { privacy ->
                                val saved = privacy.saveHistory(on)
                                settings = settings?.copy(history = saved)
                            }
                        }
                    )
                }

                SettingRow(
                    title = "Delete listening history",
                    detail = "Removes every entry."
                ) {
                    Text(
                        text = "Delete…",
                        style = HitoTypography.smallMedium,
                        color = Color(0xFFF0A08C),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable(role = Role.Button, onClick = { confirmingDelete = true })
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    )
                }
            }

            SettingsGroup(title = "What Hito sends out") {
                SettingRow(
                    title = "Look up artists on MusicBrainz",
                    detail = "Sends track codes, artist links and sometimes artist names.",
                    divided = true
                ) {
                    SettingSwitch(
                        checked = loaded.artistLookup,
                        label = "Look up artists on MusicBrainz",
                        onCheckedChange = { on ->
                            save { privacy ->
                                val updated = privacy.saveLookup(Privacy.Lookup.ARTIST_LOOKUP, on)
                                settings = settings?.copy(artistLookup = updated.artistLookup)
                            }
                        }
                    )
                }

                val serviceSearch = loaded.automaticServiceSearch
                SettingRow(
                    title = "Fetch album covers",
                    detail = "Uses only a MusicBrainz identifier.",
                    divided = serviceSearch != null
                ) {
                    SettingSwitch(
                        checked = loaded.artwork,
                        label = "Fetch album covers",
                        onCheckedChange = { on ->
                            save { privacy ->
                                val updated = privacy.saveLookup(Privacy.Lookup.ARTWORK, on)
                                settings = settings?.copy(artwork = updated.artwork)
                            }
                        }
                    )
                }

                if (serviceSearch != null) {
                    SettingRow(
                        title = "Search connected services",
                        detail = "Sends search text and album track details to connected plugins."
                    ) {
                        SettingSwitch(
                            checked = serviceSearch,
                            label = "Search connected services",
                            onCheckedChange = { on ->
                                save { privacy ->
                                    val updated = privacy.saveLookup(Privacy.Lookup.SERVICE_SEARCH, on)
                                    settings = settings?.copy(automaticServiceSearch = updated.automaticServiceSearch)
                                }
                            }
                        )
                    }
                }
            }

            val currentProblem = problem
            if (currentProblem != null) {
                Text(
                    text = currentProblem,
                    style = HitoTypography.small,
                    color = HitoColors.Alert
                )
            }
            val currentNotice = notice
            if (currentNotice != null) {
                Text(
                    text = currentNotice,
                    style = HitoTypography.small,
                    color = HitoColors.Soft
                )
            }
        } else if (failed) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "These settings didn't load.",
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

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Delete your listening history?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "Every entry is removed. History and Recently played start again from nothing. This can't be undone.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        scope.launch {
                            save { privacy ->
                                privacy.deleteHistory()
                                notice = "Listening history deleted."
                            }
                        }
                    }
                ) {
                    Text("Delete history", color = HitoColors.Danger, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }

    val pendingChange = lockChange
    if (pendingChange != null) {
        LockChangeSheet(
            change = pendingChange,
            onDismiss = { lockChange = null },
            onSave = { pin, password ->
                val currentApi = api ?: return@LockChangeSheet null
                try {
                    val privacy = Privacy(currentApi)
                    val lock = if (pendingChange.remove) {
                        privacy.removePin(password = password)
                    } else {
                        privacy.saveLock(
                            pin = pin,
                            idleMinutes = pendingChange.idleMinutes,
                            password = password
                        )
                    }
                    settings = settings?.copy(
                        pinEnabled = lock.pinEnabled,
                        idleMinutes = lock.idleMinutes
                    )
                    null
                } catch (error: CancellationException) {
                    throw error
                } catch (_: HitoAPI.Problem.Refused) {
                    "That password didn't work, or the PIN isn't 4 to 8 digits."
                } catch (error: Exception) {
                    model.handle(error)
                    "This didn't save. Try again."
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LockChangeSheet(
    change: LockChange,
    onDismiss: () -> Unit,
    onSave: suspend (String?, String) -> String?
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var pin by remember(change.id) { mutableStateOf("") }
    var password by remember(change.id) { mutableStateOf("") }
    var problem by remember(change.id) { mutableStateOf<String?>(null) }
    var saving by remember(change.id) { mutableStateOf(false) }

    val title = when {
        change.remove -> "Remove the PIN?"
        change.pin -> "Choose a PIN"
        else -> "Confirm it's you"
    }
    val description = when {
        change.remove -> "Enter your password. The screen won't lock until you set a PIN again."
        change.pin -> "Use 4 to 8 digits. The screen locks after a while without use, and the PIN opens it."
        else -> "Enter your password to change when the screen locks."
    }
    val buttonTitle = if (change.remove) {
        if (saving) "Removing…" else "Remove PIN"
    } else {
        if (saving) "Saving…" else "Save"
    }
    val enabled = !saving && password.isNotEmpty() && (!change.pin || pin.isNotEmpty())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Field,
        contentColor = HitoColors.Text,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp, bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Line)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = title,
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = description,
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            if (change.pin) {
                SheetPasswordField(
                    value = pin,
                    onValueChange = { pin = it },
                    placeholder = "New PIN",
                    keyboardType = KeyboardType.NumberPassword
                )
            }
            SheetPasswordField(
                value = password,
                onValueChange = { password = it },
                placeholder = "Your password",
                keyboardType = KeyboardType.Password
            )
            val currentProblem = problem
            if (currentProblem != null) {
                Text(
                    text = currentProblem,
                    style = HitoTypography.small,
                    color = HitoColors.Alert
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .alpha(if (enabled) 1f else 0.45f)
                    .then(
                        if (change.remove) {
                            Modifier.border(1.dp, HitoColors.Danger.copy(alpha = 0.5f), CircleShape)
                        } else {
                            Modifier.background(HitoColors.Accent)
                        }
                    )
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = {
                            scope.launch {
                                saving = true
                                val result = onSave(if (change.pin) pin else null, password)
                                saving = false
                                problem = result
                                if (result == null) {
                                    onDismiss()
                                }
                            }
                        }
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = buttonTitle,
                    style = HitoTypography.bodyStrong,
                    color = if (change.remove) HitoColors.Danger else HitoColors.OnAccent
                )
            }
        }
    }
}

@Composable
internal fun SheetPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Password
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .background(HitoColors.Ground)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = placeholder },
            textStyle = HitoTypography.body.copy(color = HitoColors.Text),
            singleLine = true,
            cursorBrush = SolidColor(HitoColors.Focus),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                autoCorrectEnabled = false
            ),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = HitoTypography.body,
                            color = HitoColors.Quiet
                        )
                    }
                    innerTextField()
                }
            }
        )
    }
}

private fun idleLabel(minutes: Int): String = when (minutes) {
    0 -> "Never"
    60 -> "1 hour"
    else -> "$minutes minutes"
}
