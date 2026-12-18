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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.AccountPicture
import app.hito.android.core.AppModel
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoIcon
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.admin.Admin
import app.hito.kit.admin.MusicFolder
import app.hito.kit.admin.ServerAccount
import app.hito.kit.admin.ServerDirectory
import app.hito.kit.admin.ServerLibrary
import app.hito.kit.admin.SharedCorrection
import app.hito.kit.admin.SharedCorrectionPage
import app.hito.kit.api.HitoAPI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicSettingsScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val step by model.step.collectAsState()
    val scope = rememberCoroutineScope()

    val isAdmin = (step as? AppModel.Step.SignedIn)?.user?.admin == true

    var libraries by remember { mutableStateOf<List<ServerLibrary>?>(null) }
    var folders by remember { mutableStateOf<List<MusicFolder>?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<MusicFolder?>(null) }
    var confirmingMissing by remember { mutableStateOf(false) }

    val shared = libraries?.firstOrNull { !it.personal } ?: libraries?.firstOrNull()
    val anyScanning = folders?.any { it.scanning != null } == true

    suspend fun load(isRefresh: Boolean = false) {
        val currentApi = api ?: return
        if (isRefresh) {
            refreshing = true
        }
        val admin = Admin(currentApi)
        try {
            val found = admin.libraries()
            libraries = found
            val targetLibrary = found.firstOrNull { !it.personal } ?: found.firstOrNull()
            if (isAdmin && targetLibrary != null) {
                folders = admin.folders(targetLibrary.id)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            libraries = libraries ?: emptyList()
            problem = "Music settings didn't load. Pull to try again."
            model.handle(error)
        } finally {
            refreshing = false
        }
    }

    suspend fun act(success: String, work: suspend (Admin) -> Unit) {
        val currentApi = api ?: return
        problem = null
        try {
            work(Admin(currentApi))
            note = success
            load()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "That didn't work. Try again."
            model.handle(error)
        }
    }

    suspend fun removeMissing(library: ServerLibrary) {
        val currentApi = api ?: return
        problem = null
        try {
            note = Admin(currentApi).removeMissing(library.id)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Nothing was removed. Try again."
            model.handle(error)
        }
    }

    LaunchedEffect(api, isAdmin) {
        load()
    }

    LaunchedEffect(anyScanning, shared?.id, api) {
        while (anyScanning) {
            delay(2000L)
            val currentApi = api ?: return@LaunchedEffect
            val targetShared = shared ?: return@LaunchedEffect
            val fresh = try {
                Admin(currentApi).folders(targetShared.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (fresh != null) {
                folders = fresh
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { load(isRefresh = true) } },
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            if (isAdmin && shared != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Music folders",
                            style = HitoTypography.section,
                            color = HitoColors.Text,
                            modifier = Modifier.semantics { heading() }
                        )
                        OutlineButton(title = "Add folder") {
                            adding = true
                        }
                    }
                    Text(
                        text = "Your originals stay exactly where they are.",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )

                    val loadedFolders = folders
                    if (loadedFolders != null) {
                        if (loadedFolders.isEmpty()) {
                            Text(
                                text = "No folders yet. Add one the server can read.",
                                style = HitoTypography.small,
                                color = HitoColors.Soft,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                        loadedFolders.forEach { folder ->
                            var menuOpen by remember(folder.id) { mutableStateOf(false) }
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 64.dp)
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(HitoColors.Tile),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        HitoIcon(name = "folder", size = 20.dp, tint = HitoColors.Quiet)
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = folder.name,
                                            style = HitoTypography.bodyMedium,
                                            color = HitoColors.Text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = folder.status,
                                            style = HitoTypography.small,
                                            color = if (folder.available) HitoColors.Quiet else HitoColors.Warning
                                        )
                                    }
                                    TextAction(title = "Scan") {
                                        scope.launch {
                                            act("Scanning ${folder.name}.") { it.scan(folder.id) }
                                        }
                                    }
                                    Box {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .clickable(
                                                    role = Role.Button,
                                                    onClickLabel = "More for ${folder.name}",
                                                    onClick = { menuOpen = true }
                                                )
                                                .semantics { contentDescription = "More for ${folder.name}" },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            HitoIcon(name = "more", size = 18.dp, tint = HitoColors.Text)
                                        }
                                        DropdownMenu(
                                            expanded = menuOpen,
                                            onDismissRequest = { menuOpen = false },
                                            modifier = Modifier.background(HitoColors.Menu)
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "Remove folder…",
                                                        style = HitoTypography.small,
                                                        color = HitoColors.Danger
                                                    )
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    removing = folder
                                                }
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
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

                    SettingRow(
                        title = "Scan all folders",
                        detail = "Finds new files and changed tags.",
                        divided = true
                    ) {
                        OutlineButton(title = "Scan all") {
                            scope.launch {
                                act("Scanning every folder.") { it.scanAll(shared.id) }
                            }
                        }
                    }

                    SettingRow(
                        title = "Tracks with missing files",
                        detail = "Kept for 30 days after their files disappear, then removed. Tracks in playlists, likes or downloads are kept.",
                        divided = true
                    ) {
                        Text(
                            text = "Remove now…",
                            style = HitoTypography.smallMedium,
                            color = Color(0xFFF0A08C),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable(role = Role.Button, onClick = { confirmingMissing = true })
                                .padding(vertical = 12.dp)
                        )
                    }

                    Text(
                        text = "Folder on another drive? Share it in Hito Setup on the server computer, then add it here.",
                        style = HitoTypography.small,
                        color = HitoColors.Quiet,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
            }

            val currentNote = note
            if (currentNote != null) {
                Text(
                    text = currentNote,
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

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Libraries you can listen to",
                    style = HitoTypography.section,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                val loadedLibraries = libraries
                if (loadedLibraries != null) {
                    if (loadedLibraries.isEmpty()) {
                        Text(
                            text = "None yet. An administrator gives you access.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                    loadedLibraries.forEach { library ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 64.dp)
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(HitoColors.Tile),
                                    contentAlignment = Alignment.Center
                                ) {
                                    HitoIcon(name = "library", size = 20.dp, tint = HitoColors.Quiet)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = library.name,
                                        style = HitoTypography.bodyMedium,
                                        color = HitoColors.Text
                                    )
                                    Text(
                                        text = if (library.personal) {
                                            "Only you · read-only"
                                        } else {
                                            "Shared on this server · read-only"
                                        },
                                        style = HitoTypography.small,
                                        color = HitoColors.Quiet
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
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

            ArtistDetailsSettings()
        }
    }

    val folderToRemove = removing
    if (folderToRemove != null) {
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Remove ${folderToRemove.name}?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "Hito stops reading it. The files stay where they are. Its tracks show as missing until you add it again.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        scope.launch {
                            act("Removed ${folderToRemove.name}. Its files are untouched.") {
                                it.removeFolder(folderToRemove.id, revision = folderToRemove.revision)
                            }
                        }
                    }
                ) {
                    Text("Remove folder", color = HitoColors.Danger, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }

    if (confirmingMissing && shared != null) {
        AlertDialog(
            onDismissRequest = { confirmingMissing = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Remove tracks with missing files?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "Tracks whose files are gone are removed from the library now. Tracks in playlists, likes or downloads stay.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingMissing = false
                        scope.launch { removeMissing(shared) }
                    }
                ) {
                    Text("Remove now", color = HitoColors.Danger, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingMissing = false }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }

    if (adding && shared != null) {
        FolderPickerSheet(
            library = shared,
            onDismiss = { adding = false },
            onAdded = { name ->
                note = "Added $name. Scanning it now."
                scope.launch { load() }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderPickerSheet(
    library: ServerLibrary,
    onDismiss: () -> Unit,
    onAdded: (String) -> Unit
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var trail by remember { mutableStateOf<List<ServerDirectory>>(emptyList()) }
    var entries by remember { mutableStateOf<List<ServerDirectory>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    suspend fun reload() {
        val currentApi = api ?: return
        entries = null
        problem = null
        try {
            val last = trail.lastOrNull()
            entries = if (last != null) {
                Admin(currentApi).browse(last.place)
            } else {
                Admin(currentApi).sharedDirectories()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            entries = emptyList()
            problem = "The server's folders didn't load. Try again."
            model.handle(error)
        }
    }

    suspend fun addDirectory(directory: ServerDirectory) {
        val currentApi = api ?: return
        working = true
        try {
            Admin(currentApi).addFolder(directory.place, to = library.id)
            onAdded(directory.name)
            onDismiss()
        } catch (error: CancellationException) {
            throw error
        } catch (error: HitoAPI.Problem.Refused) {
            problem = if (error.status == 409) {
                "${directory.name} is already in the library, or inside a folder that is."
            } else {
                "${directory.name} wasn't added. Try again."
            }
        } catch (error: Exception) {
            problem = "${directory.name} wasn't added. Try again."
            model.handle(error)
        } finally {
            working = false
        }
    }

    LaunchedEffect(api) {
        reload()
    }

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
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (trail.isNotEmpty()) {
                        TextAction(title = "Up") {
                            trail = trail.dropLast(1)
                            scope.launch { reload() }
                        }
                    }
                    Text(
                        text = "Add folder",
                        style = HitoTypography.pageTitle,
                        color = HitoColors.Text,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                TextAction(title = "Cancel", onClick = onDismiss)
            }

            Text(
                text = if (trail.isEmpty()) {
                    "Folders the server shares"
                } else {
                    trail.joinToString(" / ") { it.name }
                },
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                val loadedEntries = entries
                if (loadedEntries != null) {
                    if (loadedEntries.isEmpty()) {
                        Text(
                            text = if (trail.isEmpty()) {
                                "The server shares no folders yet. Share one in Hito Setup on the server computer."
                            } else {
                                "No folders inside."
                            },
                            style = HitoTypography.small,
                            color = HitoColors.Soft,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                    loadedEntries.forEach { entry ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = {
                                            trail = trail + entry
                                            scope.launch { reload() }
                                        }
                                    )
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HitoIcon(name = "folder", size = 20.dp, tint = HitoColors.Quiet)
                                Text(
                                    text = entry.name,
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                HitoIcon(name = "chevron-right", size = 14.dp, tint = HitoColors.Quiet)
                            }
                            HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 80.dp),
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

            val currentProblem = problem
            if (currentProblem != null) {
                Text(
                    text = currentProblem,
                    style = HitoTypography.small,
                    color = HitoColors.Alert
                )
            }

            val current = trail.lastOrNull()
            if (current != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .alpha(if (working) 0.5f else 1f)
                        .background(HitoColors.Accent)
                        .clickable(
                            enabled = !working,
                            role = Role.Button,
                            onClick = { scope.launch { addDirectory(current) } }
                        )
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (working) "Adding…" else "Add ${current.name}",
                        style = HitoTypography.bodyStrong,
                        color = HitoColors.OnAccent
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsSettingsScreen(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val step by model.step.collectAsState()
    val scope = rememberCoroutineScope()

    val me = (step as? AppModel.Step.SignedIn)?.user?.id

    var accounts by remember { mutableStateOf<List<ServerAccount>?>(null) }
    var library by remember { mutableStateOf<ServerLibrary?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ServerAccount?>(null) }

    suspend fun load(isRefresh: Boolean = false) {
        val currentApi = api ?: return
        if (isRefresh) {
            refreshing = true
        }
        val admin = Admin(currentApi)
        try {
            accounts = admin.accounts()
            library = admin.libraries().firstOrNull { !it.personal }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            accounts = accounts ?: emptyList()
            problem = "Accounts didn't load. Pull to try again."
            model.handle(error)
        } finally {
            refreshing = false
        }
    }

    suspend fun setAccess(account: ServerAccount, targetLibrary: ServerLibrary, granted: Boolean) {
        val currentApi = api ?: return
        problem = null
        try {
            Admin(currentApi).setAccess(library = targetLibrary.id, account = account.id, to = granted)
            note = if (granted) {
                "${account.name} can listen to ${targetLibrary.name}."
            } else {
                "${account.name} can't listen to ${targetLibrary.name} anymore."
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "Access didn't change. Try again."
            model.handle(error)
        }
    }

    LaunchedEffect(api) {
        load()
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { load(isRefresh = true) } },
        modifier = modifier
            .fillMaxSize()
            .background(HitoColors.Ground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "People",
                    style = HitoTypography.section,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                OutlineButton(title = "Create account") {
                    creating = true
                }
            }
            Text(
                text = "Each account has its own playlists, likes and listening history.",
                style = HitoTypography.small,
                color = HitoColors.Quiet
            )

            val currentNote = note
            if (currentNote != null) {
                Text(
                    text = currentNote,
                    style = HitoTypography.small,
                    color = HitoColors.Soft,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            val currentProblem = problem
            if (currentProblem != null) {
                Text(
                    text = currentProblem,
                    style = HitoTypography.small,
                    color = HitoColors.Alert,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            val loadedAccounts = accounts
            if (loadedAccounts != null) {
                loadedAccounts.forEach { account ->
                    var menuOpen by remember(account.id) { mutableStateOf(false) }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 72.dp)
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AccountPicture(
                                id = account.id,
                                name = account.name,
                                version = account.avatarVersion,
                                fill = HitoColors.Tile,
                                font = HitoTypography.bodyStrong
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = account.name,
                                    style = HitoTypography.bodyMedium,
                                    color = HitoColors.Text
                                )
                                Text(
                                    text = account.hint(),
                                    style = HitoTypography.small,
                                    color = HitoColors.Quiet
                                )
                            }
                            if (account.id == me) {
                                Text(
                                    text = "You",
                                    style = HitoTypography.small,
                                    color = HitoColors.Soft
                                )
                            } else {
                                Box {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .clickable(
                                                role = Role.Button,
                                                onClickLabel = "More for ${account.name}",
                                                onClick = { menuOpen = true }
                                            )
                                            .semantics { contentDescription = "More for ${account.name}" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        HitoIcon(name = "more", size = 18.dp, tint = HitoColors.Text)
                                    }
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                        modifier = Modifier.background(HitoColors.Menu)
                                    ) {
                                        val sharedLibrary = library
                                        if (!account.admin && sharedLibrary != null) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "Give access to ${sharedLibrary.name}",
                                                        style = HitoTypography.small,
                                                        color = HitoColors.Text
                                                    )
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    scope.launch { setAccess(account, sharedLibrary, true) }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "Remove access to ${sharedLibrary.name}",
                                                        style = HitoTypography.small,
                                                        color = HitoColors.Text
                                                    )
                                                },
                                                onClick = {
                                                    menuOpen = false
                                                    scope.launch { setAccess(account, sharedLibrary, false) }
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Delete account…",
                                                    style = HitoTypography.small,
                                                    color = HitoColors.Danger
                                                )
                                            },
                                            onClick = {
                                                menuOpen = false
                                                deleting = account
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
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

            SharedCorrectionsSection(modifier = Modifier.padding(top = 28.dp))
        }
    }

    if (creating) {
        NewAccountSheet(
            onDismiss = { creating = false },
            onCreate = { username, password ->
                val currentApi = api ?: return@NewAccountSheet "Sign in again to create accounts."
                try {
                    Admin(currentApi).createAccount(username = username, password = password)
                    note = "Created ${username.trim()}. Give them access to a library so they can listen."
                    load()
                    null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: HitoAPI.Problem.Refused) {
                    when (error.status) {
                        409 -> "That username is taken."
                        422 -> "Use a username without spaces and a password of at least 12 characters."
                        else -> "The account wasn't created. Try again."
                    }
                } catch (error: Exception) {
                    model.handle(error)
                    "The account wasn't created. Try again."
                }
            }
        )
    }

    val targetToDelete = deleting
    if (targetToDelete != null) {
        DeleteAccountSheet(
            account = targetToDelete,
            onDismiss = { deleting = null },
            onDelete = {
                val currentApi = api ?: return@DeleteAccountSheet "Sign in again to delete accounts."
                try {
                    Admin(currentApi).deleteAccount(targetToDelete.id, username = targetToDelete.username)
                    note = "Deleted ${targetToDelete.name}."
                    load()
                    null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    model.handle(error)
                    "${targetToDelete.name} wasn't deleted. Try again."
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewAccountSheet(
    onDismiss: () -> Unit,
    onCreate: suspend (String, String) -> String?
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val enabled = !saving && username.trim().isNotEmpty() && password.isNotEmpty()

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
                text = "Create account",
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "They sign in with these. Share the password privately; they can change it in Profile.",
                style = HitoTypography.small,
                color = HitoColors.Soft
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
                    value = username,
                    onValueChange = { username = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Username" },
                    textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                    singleLine = true,
                    cursorBrush = SolidColor(HitoColors.Focus),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (username.isEmpty()) {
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
            SheetPasswordField(
                value = password,
                onValueChange = { password = it },
                placeholder = "Password, at least 12 characters"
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
                            if (password.length < 12) {
                                problem = "Use a password of at least 12 characters."
                                return@clickable
                            }
                            scope.launch {
                                saving = true
                                val result = onCreate(username, password)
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
                    text = if (saving) "Creating…" else "Create account",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.OnAccent
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeleteAccountSheet(
    account: ServerAccount,
    onDismiss: () -> Unit,
    onDelete: suspend () -> String?
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var typed by remember(account.id) { mutableStateOf("") }
    var problem by remember(account.id) { mutableStateOf<String?>(null) }
    var working by remember(account.id) { mutableStateOf(false) }

    val enabled = !working && typed == account.username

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
                text = "Delete ${account.name}?",
                style = HitoTypography.playing,
                color = HitoColors.Text,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Their playlists, likes, history and connections are deleted. The music library stays. This can't be undone.",
                style = HitoTypography.small,
                color = HitoColors.Soft
            )
            Text(
                text = "Type ${account.username} to confirm.",
                style = HitoTypography.small,
                color = HitoColors.Quiet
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
                    value = typed,
                    onValueChange = { typed = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Type ${account.username} to confirm" },
                    textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                    singleLine = true,
                    cursorBrush = SolidColor(HitoColors.Focus),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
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
                    .alpha(if (enabled) 1f else 0.45f)
                    .border(1.dp, Color(0xFF5A3A32), CircleShape)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = {
                            scope.launch {
                                working = true
                                val result = onDelete()
                                working = false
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
                    text = if (working) "Deleting…" else "Delete account",
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.Danger
                )
            }
        }
    }
}

@Composable
fun SharedCorrectionsSection(modifier: Modifier = Modifier) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()

    var page by remember { mutableStateOf<SharedCorrectionPage?>(null) }
    var offset by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var requests by remember { mutableStateOf<Map<String, UUID>>(emptyMap()) }

    suspend fun load() {
        val currentApi = api ?: return
        try {
            page = Admin(currentApi).sharedCorrections(offset = offset)
            failed = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            model.handle(error)
        }
    }

    suspend fun toggle(correction: SharedCorrection) {
        val currentApi = api ?: return
        val request = requests[correction.id] ?: UUID.randomUUID()
        requests = requests + (correction.id to request)
        working = correction.id
        problem = null
        try {
            note = Admin(currentApi).toggle(correction, request = request)
            requests = requests - correction.id
            load()
        } catch (error: CancellationException) {
            throw error
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) {
                requests = requests - correction.id
                problem = "This correction changed since it loaded. Hito reloaded it; try again."
                load()
            } else {
                problem = "The correction didn't change. Try again."
                model.handle(error)
            }
        } catch (error: Exception) {
            problem = "The correction didn't change. Try again."
            model.handle(error)
        } finally {
            working = null
        }
    }

    LaunchedEffect(offset, api) {
        load()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Shared artist corrections",
            style = HitoTypography.section,
            color = HitoColors.Text,
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .padding(vertical = 8.dp)
                .semantics { heading() }
        )
        Text(
            text = "Corrections an administrator applied for every account. Withdrawing one restores the reviews it hid.",
            style = HitoTypography.small,
            color = HitoColors.Quiet
        )
        val currentNote = note
        if (currentNote != null) {
            Text(
                text = currentNote,
                style = HitoTypography.small,
                color = HitoColors.Soft,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        val currentProblem = problem
        if (currentProblem != null) {
            Text(
                text = currentProblem,
                style = HitoTypography.small,
                color = HitoColors.Alert,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        if (failed) {
            Text(
                text = "Hito couldn't read the shared corrections. Pull to try again.",
                style = HitoTypography.small,
                color = HitoColors.Alert,
                modifier = Modifier.padding(top = 8.dp)
            )
        } else {
            val loadedPage = page
            if (loadedPage != null) {
                if (loadedPage.items.isEmpty()) {
                    Text(
                        text = "None yet.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                loadedPage.items.forEachIndexed { index, correction ->
                    val detailText = listOfNotNull(correction.status, correction.detail).joinToString(" · ")
                    SettingRow(
                        title = correction.title,
                        detail = detailText,
                        divided = index < loadedPage.items.lastIndex
                    ) {
                        val buttonLabel = when {
                            working == correction.id -> "…"
                            correction.applied -> "Withdraw"
                            else -> "Restore"
                        }
                        val actionWord = if (correction.applied) "Withdraw" else "Restore"
                        OutlineButton(
                            title = buttonLabel,
                            enabled = working == null,
                            modifier = Modifier.semantics {
                                contentDescription = "$actionWord shared correction ${loadedPage.offset + index + 1}"
                            }
                        ) {
                            scope.launch { toggle(correction) }
                        }
                    }
                }
                if (loadedPage.total > loadedPage.limit) {
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlineButton(
                            title = "Previous",
                            enabled = loadedPage.offset > 0
                        ) {
                            offset = maxOf(0, offset - loadedPage.limit)
                        }
                        OutlineButton(
                            title = "Next",
                            enabled = loadedPage.offset + loadedPage.limit < loadedPage.total
                        ) {
                            offset += loadedPage.limit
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
        }
    }
}
