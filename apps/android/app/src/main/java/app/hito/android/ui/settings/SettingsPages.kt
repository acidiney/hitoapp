package app.hito.android.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import app.hito.android.core.AccountPicture
import app.hito.android.core.AppModel
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalReduceMotion
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.onboarding.PrivacyPolicyScreen
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.api.HitoAPI
import app.hito.kit.lyrics.LyricChoices
import app.hito.kit.playback.StreamingQuality
import app.hito.kit.plugins.Plugins
import app.hito.kit.profile.Device
import app.hito.kit.profile.PasswordChange
import app.hito.kit.profile.Profile
import app.hito.kit.profile.SourceOrder
import app.hito.kit.queue.AutomaticCopies
import app.hito.kit.queue.KeepPlayedTracks
import app.hito.kit.session.User
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .padding(vertical = 8.dp)
                .semantics { heading() }
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
fun SettingRow(
    title: String,
    detail: String? = null,
    divided: Boolean = false,
    modifier: Modifier = Modifier,
    control: @Composable () -> Unit = {}
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Text
                )
                if (detail != null) {
                    Text(
                        text = detail,
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
            }
            control()
        }
        if (divided) {
            HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
        }
    }
}

@Composable
fun OutlineButton(
    title: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(CircleShape)
            .alpha(if (enabled) 1f else 0.45f)
            .border(1.dp, HitoColors.Line, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = HitoTypography.bodyMedium,
            color = HitoColors.Text
        )
    }
}

@Composable
fun SettingSwitch(
    checked: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    onCheckedChange: suspend (Boolean) -> Unit
) {
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }

    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 180),
        label = "switch_thumb"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clickable(
                enabled = !saving,
                role = Role.Switch,
                onClick = {
                    if (saving) return@clickable
                    saving = true
                    scope.launch {
                        try {
                            onCheckedChange(!checked)
                        } finally {
                            saving = false
                        }
                    }
                }
            )
            .semantics {
                contentDescription = label
                stateDescription = if (checked) "On" else "Off"
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 26.dp)
                .alpha(if (saving) 0.6f else 1f)
                .clip(CircleShape)
                .background(if (checked) HitoColors.Accent else HitoColors.Line)
                .padding(4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (checked) HitoColors.OnAccent else HitoColors.Soft)
            )
        }
    }
}

@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val context = LocalContext.current
    val api by model.api.collectAsState()
    val step by model.step.collectAsState()
    val scope = rememberCoroutineScope()

    val user = (step as? AppModel.Step.SignedIn)?.user

    var name by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf<List<Device>?>(null) }
    var devicesNote by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var confirmingSignOut by remember { mutableStateOf(false) }
    var changingPassword by remember { mutableStateOf(false) }
    var passwordNote by remember { mutableStateOf<String?>(null) }
    var photoBusy by remember { mutableStateOf(false) }
    var deletingAccount by remember { mutableStateOf(false) }

    suspend fun loadDevices() {
        val currentApi = api ?: return
        try {
            devices = Profile(currentApi).devices()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Your devices didn't load."
            devices = emptyList()
            model.handle(error)
        }
    }

    suspend fun uploadPhoto(uri: Uri) {
        val currentApi = api ?: return
        photoBusy = true
        problem = null
        try {
            val jpeg = withContext(Dispatchers.IO) { squareJpeg(context, uri, side = 1024) }
            if (jpeg == null) {
                problem = "That photo couldn't be opened. Choose another one."
                return
            }
            model.renamed(Profile(currentApi).setPhoto(jpeg))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Profile.PhotoProblem) {
            problem = error.errorMessage
        } catch (error: Exception) {
            problem = "Your photo didn't save. Try again."
            model.handle(error)
        } finally {
            photoBusy = false
        }
    }

    suspend fun removePhoto() {
        val currentApi = api ?: return
        photoBusy = true
        problem = null
        try {
            model.renamed(Profile(currentApi).removePhoto())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Your photo is still there. Try again."
            model.handle(error)
        } finally {
            photoBusy = false
        }
    }

    suspend fun rename() {
        val currentApi = api ?: return
        problem = null
        try {
            val updated = Profile(currentApi).rename(name)
            model.renamed(updated)
            name = updated.displayName ?: ""
            saved = true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Your name didn't save. Try again."
            model.handle(error)
        }
    }

    suspend fun signOutOthers() {
        val currentApi = api ?: return
        try {
            val count = Profile(currentApi).signOutOthers()
            devicesNote = if (count == 1) "Signed out 1 other device." else "Signed out $count other devices."
            loadDevices()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Your other devices are still signed in. Try again."
            model.handle(error)
        }
    }

    suspend fun signOutDevice(device: Device) {
        val currentApi = api ?: return
        problem = null
        try {
            Profile(currentApi).signOut(device.id)
            devices = devices?.filterNot { it.id == device.id }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "${device.name} is still signed in. Try again."
            model.handle(error)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch { uploadPhoto(uri) }
        }
    }

    LaunchedEffect(api, user?.id) {
        name = user?.displayName ?: ""
        loadDevices()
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
        if (user != null) {
            SettingsGroup(title = "Photo") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AccountPicture(
                            user = user,
                            size = 72.dp,
                            fill = HitoColors.Tile,
                            font = HitoTypography.pageTitle
                        )
                        if (photoBusy) {
                            CircularProgressIndicator(
                                color = HitoColors.Text,
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .alpha(if (photoBusy) 0.5f else 1f)
                                .border(1.dp, HitoColors.Line, CircleShape)
                                .clickable(
                                    enabled = !photoBusy,
                                    role = Role.Button,
                                    onClick = {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (user.avatarVersion == null) "Choose photo" else "Change photo",
                                style = HitoTypography.smallMedium,
                                color = HitoColors.Text
                            )
                        }
                        if (user.avatarVersion != null) {
                            Text(
                                text = "Remove photo",
                                style = HitoTypography.smallMedium,
                                color = HitoColors.Focus,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clickable(
                                        enabled = !photoBusy,
                                        role = Role.Button,
                                        onClick = { scope.launch { removePhoto() } }
                                    )
                                    .padding(vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        SettingsGroup(title = "Name") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(HitoColors.Field)
                        .border(1.dp, HitoColors.Line, CircleShape)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { next ->
                            name = next
                            saved = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Display name" },
                        textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                        singleLine = true,
                        cursorBrush = SolidColor(HitoColors.Focus),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (name.isEmpty()) {
                                    Text(
                                        text = user?.username ?: "",
                                        style = HitoTypography.body,
                                        color = HitoColors.Quiet
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlineButton(
                        title = "Save name",
                        enabled = name.trim() != (user?.displayName ?: "")
                    ) {
                        scope.launch { rename() }
                    }
                    if (saved) {
                        Text(
                            text = "Saved.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                }

                Text(
                    text = "Leave it blank to show your username, ${user?.username ?: ""}.",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
        }

        SettingsGroup(title = "Password") {
            SettingRow(
                title = "Change your password",
                detail = passwordNote ?: "Other devices sign out when it changes."
            ) {
                OutlineButton(title = "Change") {
                    changingPassword = true
                }
            }
        }

        SettingsGroup(title = "Devices") {
            val loadedDevices = devices
            if (loadedDevices != null) {
                loadedDevices.forEachIndexed { index, device ->
                    SettingRow(
                        title = device.name,
                        detail = if (device.current) {
                            "This device"
                        } else {
                            "Last used ${formatRelativeInstant(device.lastSeen)}"
                        },
                        divided = index < loadedDevices.lastIndex
                    ) {
                        if (!device.current) {
                            Text(
                                text = "Sign out",
                                style = HitoTypography.smallMedium,
                                color = HitoColors.Focus,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Sign out ${device.name}",
                                        onClick = { scope.launch { signOutDevice(device) } }
                                    )
                                    .semantics { contentDescription = "Sign out ${device.name}" }
                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                            )
                        }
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
            if (loadedDevices?.any { !it.current } == true) {
                Text(
                    text = "Sign out everywhere else",
                    style = HitoTypography.smallStrong,
                    color = HitoColors.Focus,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clickable(role = Role.Button, onClick = { scope.launch { signOutOthers() } })
                        .padding(vertical = 10.dp)
                )
            }
        }

        if (user != null) {
            SettingsGroup(title = "Delete account") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Delete your account and its private data from this server. This cannot be undone.",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                    Text(
                        text = "Delete my account",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Danger,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable(role = Role.Button, onClick = { deletingAccount = true })
                            .padding(vertical = 10.dp)
                    )
                }
            }
        }

        val currentDevicesNote = devicesNote
        if (currentDevicesNote != null) {
            Text(
                text = currentDevicesNote,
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
        }

        Text(
            text = "Sign out of this device",
            style = HitoTypography.bodyMedium,
            color = Color(0xFFF0A08C),
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .clickable(role = Role.Button, onClick = { confirmingSignOut = true })
                .padding(vertical = 10.dp)
        )
    }

    if (confirmingSignOut) {
        AlertDialog(
            onDismissRequest = { confirmingSignOut = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Sign out of this device?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "The music stops. Sign in again to keep listening here.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingSignOut = false
                        model.signOut()
                    }
                ) {
                    Text("Sign out", color = HitoColors.Danger, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingSignOut = false }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }

    if (changingPassword) {
        PasswordSheet(
            onDismiss = { changingPassword = false },
            onSave = { current, new ->
                val currentApi = api ?: return@PasswordSheet "Sign in again to change your password."
                try {
                    passwordNote = Profile(currentApi).changePassword(current = current, new = new)
                    loadDevices()
                    null
                } catch (error: CancellationException) {
                    throw error
                } catch (_: PasswordChange.Problem.WrongPassword) {
                    "The current password isn't right."
                } catch (_: PasswordChange.Problem.TooManyTries) {
                    "Too many tries. Wait a few minutes, then try again."
                } catch (error: Exception) {
                    model.handle(error)
                    "Your password didn't change. Try again."
                }
            }
        )
    }

    if (deletingAccount && user != null) {
        DeleteMyAccountSheet(
            user = user,
            onDismiss = { deletingAccount = false },
            onDelete = { username, password ->
                val currentApi = api ?: return@DeleteMyAccountSheet "Sign in again before deleting your account."
                val contextSnapshot = model.accountDeletionContext()
                    ?: return@DeleteMyAccountSheet "Sign in again before deleting your account."
                if (contextSnapshot.address != currentApi.address || contextSnapshot.userID != user.id) {
                    return@DeleteMyAccountSheet "Sign in again before deleting your account."
                }
                try {
                    Profile(currentApi).deleteAccount(username = username, currentPassword = password)
                    model.deleteCompleted(contextSnapshot)
                    null
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Profile.DeleteAccountProblem.Conflict) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    val message = "The account changed. Check the username and current password, then try again."
                    if (user.admin) {
                        "$message If this is the server's only administrator, another administrator must already exist."
                    } else {
                        message
                    }
                } catch (_: Profile.DeleteAccountProblem.WrongPassword) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    "The current password isn't right."
                } catch (_: Profile.DeleteAccountProblem.TooManyTries) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    "Too many tries. Wait a few minutes, then try again."
                } catch (_: Profile.DeleteAccountProblem.Locked) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    model.handle(HitoAPI.Problem.Locked)
                    "This account is locked. Unlock it, then try again."
                } catch (_: Profile.DeleteAccountProblem.Unsupported) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    "This server version doesn't support deleting your account here. Ask the server operator for help."
                } catch (_: HitoAPI.Problem.NoAnswer) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    model.handle(HitoAPI.Problem.NoAnswer)
                    "Couldn't confirm deletion. Sign in again to check."
                } catch (error: Exception) {
                    if (!model.isCurrent(contextSnapshot)) return@DeleteMyAccountSheet "Your session changed. Sign in again."
                    model.handle(error)
                    "Couldn't confirm deletion. Sign in again to check."
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeleteMyAccountSheet(
    user: User,
    onDismiss: () -> Unit,
    onDelete: suspend (String, String) -> String?
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { true }
    )

    var typedUsername by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    val canDelete = !working && password.isNotEmpty() && typedUsername == user.username

    ModalBottomSheet(
        onDismissRequest = {
            if (!working) {
                onDismiss()
            }
        },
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Delete your account?",
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Your account, personal library in Hito, playlists, likes, listening history, connections and credentials are deleted from this server. Music files in your folders are left untouched. The server operator's backups may keep data until they expire. This cannot be undone.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            if (user.admin) {
                Text(
                    text = "The server's only administrator can't be deleted. Another administrator must already exist.",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
            Text(
                text = "Enter your password and type ${user.username} to confirm.",
                style = HitoTypography.small,
                color = HitoColors.Quiet
            )
            SheetPasswordField(
                value = password,
                onValueChange = { password = it },
                placeholder = "Current password",
                enabled = !working
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .background(HitoColors.Ground)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = typedUsername,
                    onValueChange = { typedUsername = it },
                    enabled = !working,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Type ${user.username} to confirm" },
                    textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                    singleLine = true,
                    cursorBrush = SolidColor(HitoColors.Focus),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (typedUsername.isEmpty()) {
                                Text(
                                    text = "Username",
                                    style = HitoTypography.body,
                                    color = HitoColors.Quiet
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }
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
                    .alpha(if (canDelete) 1f else 0.45f)
                    .border(1.dp, Color(0xFF5A3A32), CircleShape)
                    .clickable(
                        enabled = canDelete,
                        role = Role.Button,
                        onClick = {
                            if (working) return@clickable
                            working = true
                            val confirmation = typedUsername
                            val currentPassword = password
                            scope.launch {
                                val result = onDelete(confirmation, currentPassword)
                                if (result == null) {
                                    password = ""
                                    typedUsername = ""
                                }
                                problem = result
                                working = false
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
                    text = if (working) "Deleting…" else "Delete my account",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.Danger
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = !working,
                        role = Role.Button,
                        onClick = {
                            typedUsername = ""
                            password = ""
                            onDismiss()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Cancel",
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Soft
                )
            }
        }
    }
}

@Composable
fun PlaybackSettingsScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val player = LocalHitoPlayer.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var automaticLyrics by remember { mutableStateOf<Boolean?>(null) }
    var streaming by remember { mutableStateOf<StreamingQuality?>(null) }
    var order by remember { mutableStateOf<SourceOrder.Order?>(null) }
    var keep by remember { mutableStateOf<KeepPlayedTracks?>(null) }
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            val (loaded, state, kept) = coroutineScope {
                val currentOrder = async { SourceOrder(currentApi).load() }
                val plugins = async { Plugins(currentApi).load() }
                val copies = async { AutomaticCopies(currentApi).load() }
                Triple(currentOrder.await(), plugins.await(), copies.await())
            }
            names = state.connections.associate { it.id to it.name }
            order = loaded
            keep = kept
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Playback settings didn't load."
            model.handle(error)
        }
    }

    suspend fun save(next: SourceOrder.Order) {
        val currentApi = api ?: return
        problem = null
        try {
            order = SourceOrder(currentApi).save(next)
            player?.refreshFallbackPreference()
        } catch (error: CancellationException) {
            throw error
        } catch (_: HitoAPI.Problem.Refused) {
            problem = "The order changed somewhere else. Here is the latest."
            load()
        } catch (error: Exception) {
            problem = "The order didn't save. Try again."
            model.handle(error)
        }
    }

    suspend fun move(index: Int, offset: Int) {
        val current = order ?: return
        val next = current.copy(entries = current.entries.toList())
        next.move(index, byOffset = offset)
        save(next)
    }

    suspend fun keepPlayed(on: Boolean) {
        val currentApi = api ?: return
        problem = null
        try {
            keep = AutomaticCopies(currentApi).set(on)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = if (on) {
                "Keep played tracks didn't turn on. Try again."
            } else {
                "Keep played tracks didn't turn off. Try again."
            }
            model.handle(error)
        }
    }

    fun labelFor(entry: SourceOrder.Entry): Pair<String, String> = when (entry) {
        SourceOrder.Entry.LocalFiles -> "Local files" to "Audio in your music folders"
        SourceOrder.Entry.SavedCopies -> "Saved copies" to "Copies Hito saved for you"
        is SourceOrder.Entry.Provider -> (names[entry.id] ?: "Unavailable plugin") to "Plugin"
    }

    LaunchedEffect(api) {
        load()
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
        val currentOrder = order
        if (currentOrder != null) {
            SettingsGroup(title = "Source order") {
                Text(
                    text = "Hito plays the first source in this list that has the track.",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                currentOrder.entries.forEachIndexed { index, entry ->
                    val (entryTitle, entryDetail) = labelFor(entry)
                    var menuOpen by remember(entry, index) { mutableStateOf(false) }
                    SettingRow(
                        title = "${index + 1}. $entryTitle",
                        detail = entryDetail,
                        divided = index < currentOrder.entries.lastIndex
                    ) {
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Move $entryTitle",
                                        onClick = { menuOpen = true }
                                    )
                                    .semantics { contentDescription = "Move $entryTitle" },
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
                                    text = { Text("Move up", style = HitoTypography.small, color = HitoColors.Text) },
                                    enabled = index > 0,
                                    onClick = {
                                        menuOpen = false
                                        scope.launch { move(index, -1) }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move down", style = HitoTypography.small, color = HitoColors.Text) },
                                    enabled = index < currentOrder.entries.lastIndex,
                                    onClick = {
                                        menuOpen = false
                                        scope.launch { move(index, 1) }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            SettingsGroup(title = "When a source fails") {
                SettingRow(
                    title = "Try the next source",
                    detail = "Up to six sources are tried for one play."
                ) {
                    SettingSwitch(
                        checked = currentOrder.fallback,
                        label = "Try the next source if one fails",
                        onCheckedChange = { on ->
                            save(currentOrder.copy(fallback = on))
                        }
                    )
                }
            }
        } else if (problem == null) {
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

        if (player != null) {
            val quality = streaming ?: StreamingQuality.preferred(model.keyValueStore, player.account)
            SettingsGroup(title = "Streaming") {
                SettingRow(
                    title = "Streaming quality",
                    detail = "Applies when the next track opens. Remote sources keep their own quality."
                ) {
                    Box {
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = { qualityMenuExpanded = true })
                                .semantics { contentDescription = "Streaming quality, ${quality.choice}" }
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = quality.title,
                                style = HitoTypography.small,
                                color = HitoColors.Text
                            )
                            HitoIcon(name = "chevron-down", size = 14.dp, tint = HitoColors.Text)
                        }
                        DropdownMenu(
                            expanded = qualityMenuExpanded,
                            onDismissRequest = { qualityMenuExpanded = false },
                            modifier = Modifier.background(HitoColors.Menu)
                        ) {
                            StreamingQuality.entries.forEach { choice ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = choice.choice,
                                                style = HitoTypography.small,
                                                color = HitoColors.Text
                                            )
                                            if (choice == quality) {
                                                HitoIcon(name = "check", size = 14.dp, tint = HitoColors.Focus)
                                            }
                                        }
                                    },
                                    onClick = {
                                        qualityMenuExpanded = false
                                        StreamingQuality.setPreferred(choice, model.keyValueStore, player.account)
                                        streaming = choice
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val currentKeep = keep
            if (currentKeep != null) {
                SettingsGroup(title = "Played tracks") {
                    SettingRow(
                        title = "Keep played tracks",
                        detail = "Hito saves a private copy of tracks from services after you play them, and of the next two in your queue, so they start without waiting. Turning this off removes these copies. Your Downloads stay.",
                        divided = currentKeep.on
                    ) {
                        SettingSwitch(
                            checked = currentKeep.on,
                            label = "Keep played tracks",
                            onCheckedChange = { on -> keepPlayed(on) }
                        )
                    }
                    if (currentKeep.on) {
                        SettingRow(
                            title = "Space used",
                            detail = currentKeep.space
                        )
                    }
                }
            }

            SettingsGroup(title = "Lyrics") {
                val lyricsOn = automaticLyrics ?: LyricChoices.automaticEnabled(model.keyValueStore, player.account)
                SettingRow(
                    title = "Load lyrics automatically",
                    detail = "Opening Lyrics asks your first lyrics provider for the playing track."
                ) {
                    SettingSwitch(
                        checked = lyricsOn,
                        label = "Load lyrics automatically",
                        onCheckedChange = { on ->
                            LyricChoices.setAutomatic(on, model.keyValueStore, player.account)
                            automaticLyrics = on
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
    }
}

@Composable
fun AboutScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val step by model.step.collectAsState()

    var confirmingChange by remember { mutableStateOf(false) }
    var showingPrivacyPolicy by remember { mutableStateOf(false) }
    var showingFigtreeLicense by remember { mutableStateOf(false) }

    val versionText = remember(context) {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val short = info.versionName ?: "?"
            val build = PackageInfoCompat.getLongVersionCode(info)
            "$short ($build)"
        } catch (_: Exception) {
            "?"
        }
    }

    val figtreeLicenseText = remember(context, showingFigtreeLicense) {
        if (!showingFigtreeLicense) {
            ""
        } else {
            runCatching {
                context.assets.open("Figtree-OFL.txt").bufferedReader().use { it.readText() }
            }.getOrDefault("")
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
        SettingsGroup(title = "This app") {
            SettingRow(title = "Version", detail = versionText, divided = true)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Open connection, account, playback and privacy help",
                        onClick = {
                            uriHandler.openUri("https://github.com/acidiney/hitoapp/blob/e44c052dcab8151041dd302c91b93232fc917001/docs/guide/ios-support.md")
                        }
                    )
                    .semantics { contentDescription = "Hito support" }
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Hito support",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Text
                    )
                    Text(
                        text = "Connection, account, playback and privacy help. Report non-sensitive issues.",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
            }
            HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable(
                        role = Role.Button,
                        onClick = { showingPrivacyPolicy = true }
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Privacy policy",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Text
                    )
                    Text(
                        text = "What stays on your server and your device.",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
            }
            HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable(
                        role = Role.Button,
                        onClick = { showingFigtreeLicense = true }
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Figtree font license",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Text
                    )
                    Text(
                        text = "SIL Open Font License 1.1",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                HitoIcon(name = "chevron-right", size = 16.dp, tint = HitoColors.Quiet)
            }
        }

        val signedIn = step as? AppModel.Step.SignedIn
        if (signedIn != null) {
            SettingsGroup(title = "Server") {
                SettingRow(
                    title = "This app uses",
                    detail = signedIn.address.origin
                ) {
                    OutlineButton(title = "Change") {
                        confirmingChange = true
                    }
                }
            }
        }
    }

    if (confirmingChange) {
        AlertDialog(
            onDismissRequest = { confirmingChange = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Use a different place?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "The music stops and the first screen opens. You stay signed in to this server.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingChange = false
                        model.changeServer()
                    }
                ) {
                    Text("Change", color = HitoColors.Focus, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingChange = false }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }

    if (showingPrivacyPolicy) {
        PrivacyPolicyScreen(onDismiss = { showingPrivacyPolicy = false })
    }

    if (showingFigtreeLicense) {
        AlertDialog(
            onDismissRequest = { showingFigtreeLicense = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Figtree font license",
                    style = HitoTypography.heading
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = figtreeLicenseText,
                        style = HitoTypography.caption,
                        color = HitoColors.Soft
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showingFigtreeLicense = false }) {
                    Text("Done", color = HitoColors.Focus, style = HitoTypography.smallStrong)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordSheet(
    onDismiss: () -> Unit,
    onSave: suspend (String, String) -> String?
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val enabled = !saving && current.isNotEmpty() && new.isNotEmpty() && again.isNotEmpty()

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Change your password",
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "At least 12 characters. A long phrase is easier to remember. Other devices sign out when it changes.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            SheetPasswordField(
                value = current,
                onValueChange = { current = it },
                placeholder = "Current password"
            )
            SheetPasswordField(
                value = new,
                onValueChange = { new = it },
                placeholder = "New password"
            )
            SheetPasswordField(
                value = again,
                onValueChange = { again = it },
                placeholder = "New password again"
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
                    .background(HitoColors.Accent)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = {
                            val invalid = PasswordChange.problem(new = new, again = again)
                            if (invalid != null) {
                                problem = invalid
                                return@clickable
                            }
                            scope.launch {
                                saving = true
                                val result = onSave(current, new)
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
                    text = if (saving) "Changing…" else "Change password",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.OnAccent
                )
            }
        }
    }
}

private fun formatRelativeInstant(instant: Instant, now: Instant = Instant.now()): String {
    val seconds = Duration.between(instant, now).seconds.coerceAtLeast(0L)
    if (seconds < 60L) return "just now"
    val minutes = seconds / 60L
    if (minutes < 60L) return "$minutes ${if (minutes == 1L) "minute" else "minutes"} ago"
    val hours = minutes / 60L
    if (hours < 24L) return "$hours ${if (hours == 1L) "hour" else "hours"} ago"
    val days = hours / 24L
    if (days < 30L) return "$days ${if (days == 1L) "day" else "days"} ago"
    val months = days / 30L
    if (months < 12L) return "$months ${if (months == 1L) "month" else "months"} ago"
    val years = days / 365L
    return "$years ${if (years == 1L) "year" else "years"} ago"
}

private fun squareJpeg(context: Context, uri: Uri, side: Int): ByteArray? {
    val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    } ?: return null

    val width = decoded.width
    val height = decoded.height
    val edge = minOf(width, height)
    if (edge <= 0) {
        decoded.recycle()
        return null
    }
    val target = minOf(side, edge)
    val left = (width - edge) / 2
    val top = (height - edge) / 2
    val srcRect = Rect(left, top, left + edge, top + edge)
    val dstRect = Rect(0, 0, target, target)
    val output = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
    Canvas(output).drawBitmap(decoded, srcRect, dstRect, null)
    if (decoded !== output) {
        decoded.recycle()
    }
    val bytes = ByteArrayOutputStream()
    val compressed = output.compress(Bitmap.CompressFormat.JPEG, 85, bytes)
    output.recycle()
    return if (compressed) bytes.toByteArray() else null
}
