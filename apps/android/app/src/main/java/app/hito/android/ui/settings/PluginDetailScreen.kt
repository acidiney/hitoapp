package app.hito.android.ui.settings

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalNavigator
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.HitoAPI
import app.hito.kit.plugins.PluginAccount
import app.hito.kit.plugins.PluginConnection
import app.hito.kit.plugins.PluginSignIn
import app.hito.kit.plugins.Plugins
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val capabilityDescriptions: Map<String, String> = mapOf(
    "Search" to "Finds music beyond your library, only when you ask.",
    "Playback" to "Plays tracks you have no file for, after local files and saved copies.",
    "Track details" to "Fills in missing titles, artists and albums. Your own edits always win.",
    "Playlists" to "Follows or copies a playlist from a link.",
    "Covers" to "Fetches album artwork.",
    "Lyrics" to "Shows synced lyrics in now playing.",
    "Links" to "Looks up the song behind a link you paste on a track. You check the match before it becomes a source.",
    "Browse" to "Lists albums and artists from the service.",
    "Faster playback" to "Gets songs ready sooner.",
    "Featured" to "Suggests playlists on Discover."
)

private data class PendingReview(
    val digest: String,
    val wants: List<String>
)

@Composable
fun PluginDetailScreen(
    initialConnection: PluginConnection,
    modifier: Modifier = Modifier
) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val api by model.api.collectAsState()
    val pluginReturnEvent by model.pluginReturnEvent.collectAsState()
    val scope = rememberCoroutineScope()
    val isLargeFont = LocalConfiguration.current.fontScale >= 1.5f

    var connection by remember(initialConnection.id) { mutableStateOf(initialConnection) }
    var review by remember(initialConnection.id) { mutableStateOf<PendingReview?>(null) }
    var working by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var confirmingRemove by remember { mutableStateOf(false) }
    var confirmingReview by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf<PluginAccount?>(null) }
    var accountUnknown by remember { mutableStateOf(false) }
    var confirmingSignOut by remember { mutableStateOf(false) }
    var signingIn by remember { mutableStateOf<PluginSignIn.Attempt?>(null) }
    var waitingJob by remember { mutableStateOf<Job?>(null) }
    var onlyOnTheWeb by remember { mutableStateOf(false) }

    val capabilities = remember(connection.summary) {
        if (connection.summary.isEmpty()) emptyList() else connection.summary.split(" · ")
    }

    fun finishSignIn(message: String?) {
        signingIn = null
        model.forgetSignIn()
        waitingJob?.cancel()
        waitingJob = null
        problem = message
    }

    fun conclude(outcome: PluginSignIn.Outcome) {
        finishSignIn(outcome.problem(connection.name))
        if (outcome == PluginSignIn.Outcome.CONNECTED) {
            note = "Signed in to ${connection.name}."
        }
    }

    suspend fun loadAccount() {
        if (!connection.signsIn) return
        val currentApi = api ?: return
        accountUnknown = false
        try {
            account = Plugins(currentApi).account(connection.id)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            accountUnknown = true
            model.handle(error)
        }
    }

    suspend fun checkSignIn(): Boolean {
        val currentApi = api ?: return true
        val attempt = signingIn ?: return true
        val resumption = try {
            PluginSignIn(currentApi).resume(attempt)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            model.handle(error)
            val expired = !Instant.now().isBefore(attempt.expires)
            if (expired) {
                finishSignIn("Signing in with ${connection.name} timed out. Try again.")
            }
            return expired
        }
        return when (resumption) {
            is PluginSignIn.Resumption.Finished -> {
                conclude(resumption.outcome)
                loadAccount()
                true
            }
            PluginSignIn.Resumption.NotReturned -> {
                finishSignIn(null)
                note = "Sign-in stopped. Nothing was connected."
                true
            }
            PluginSignIn.Resumption.Ended -> {
                finishSignIn("Signing in with ${connection.name} did not finish. Nothing was connected. Try again.")
                true
            }
            PluginSignIn.Resumption.Waiting -> {
                if (!Instant.now().isBefore(attempt.expires)) {
                    finishSignIn("Signing in with ${connection.name} timed out. Try again.")
                    true
                } else {
                    false
                }
            }
        }
    }

    suspend fun trackSignIn() {
        if (checkSignIn()) return
        waitingJob?.cancel()
        val attempt = signingIn ?: return
        waitingJob = scope.launch {
            for (seconds in PluginSignIn.delays) {
                delay((seconds * 1000.0).toLong())
                if (signingIn?.id != attempt.id) return@launch
                if (checkSignIn()) return@launch
            }
            if (signingIn?.id == attempt.id) {
                finishSignIn("Signing in with ${connection.name} timed out. Try again.")
            }
        }
    }

    suspend fun completeSignIn(attempt: PluginSignIn.Attempt, secret: String) {
        val currentApi = api ?: return
        try {
            conclude(PluginSignIn(currentApi).complete(attempt, returnSecret = secret))
            loadAccount()
        } catch (error: CancellationException) {
            throw error
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 404) {
                finishSignIn("Signing in with ${connection.name} could not be completed. Try again.")
            } else {
                problem = "Hito hasn't finished signing in with ${connection.name} yet. Check again in a moment."
                model.handle(error)
            }
        } catch (error: Exception) {
            problem = "Hito hasn't finished signing in with ${connection.name} yet. Check again in a moment."
            model.handle(error)
        }
    }

    suspend fun startSignIn() {
        val currentApi = api ?: return
        working = true
        problem = null
        note = null
        try {
            val (attempt, url) = try {
                PluginSignIn(currentApi).begin(connection.id, revision = connection.revision)
            } catch (_: PluginSignIn.OnlyOnTheWeb) {
                onlyOnTheWeb = true
                problem = "This server needs an update before the app can sign in to ${connection.name}. Connect it on the web instead."
                return
            } catch (refused: PluginSignIn.Refused) {
                problem = refused.reason ?: "Signing in with ${connection.name} could not start. Try again."
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                problem = "Signing in with ${connection.name} could not start. Try again."
                model.handle(error)
                return
            }
            signingIn = attempt
            model.keep(attempt)
            runCatching {
                CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url.toString()))
            }.onFailure {
                problem = "Couldn't open browser to sign in to ${connection.name}."
            }
            trackSignIn()
        } finally {
            working = false
        }
    }

    suspend fun signOutPlugin() {
        val currentApi = api ?: return
        working = true
        try {
            Plugins(currentApi).signOut(connection.id)
            note = "Signed out of ${connection.name}."
            loadAccount()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "You're still signed in to ${connection.name}. Try again."
            model.handle(error)
        } finally {
            working = false
        }
    }

    suspend fun checkConnection(acceptDigest: String? = null) {
        val currentApi = api ?: return
        working = true
        problem = null
        note = null
        try {
            when (
                val result = Plugins(currentApi).check(
                    id = connection.id,
                    revision = connection.revision,
                    had = connection.capabilities,
                    signsIn = connection.signsIn,
                    accept = acceptDigest
                )
            ) {
                is Plugins.CheckResult.Updated -> {
                    review = null
                    connection = result.connection
                    note = if (acceptDigest == null) {
                        "Connection checked."
                    } else {
                        "Accepted. ${connection.name} can use it now."
                    }
                }
                is Plugins.CheckResult.Review -> {
                    review = PendingReview(digest = result.digest, wants = result.wants)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: HitoAPI.Problem.Refused) {
            problem = "${connection.name} didn't answer. Check that its service is running, then try again."
        } catch (error: Exception) {
            problem = "The check didn't finish. Try again."
            model.handle(error)
        } finally {
            working = false
        }
    }

    suspend fun removePlugin() {
        val currentApi = api ?: return
        working = true
        try {
            Plugins(currentApi).remove(connection.id, revision = connection.revision)
            navigator.pop()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = "${connection.name} is still connected. Try again."
            model.handle(error)
        } finally {
            working = false
        }
    }

    LaunchedEffect(connection.id, connection.signsIn, api) {
        if (signingIn == null) {
            val kept = model.pendingSignIn
            if (kept != null && kept.connection == connection.id) {
                signingIn = kept
                val secret = kept.returnSecret
                if (secret != null) {
                    completeSignIn(kept, secret)
                } else {
                    trackSignIn()
                }
            }
        }
        loadAccount()
    }

    LaunchedEffect(pluginReturnEvent?.sequence) {
        val event = pluginReturnEvent ?: return@LaunchedEffect
        val currentAttempt = signingIn ?: model.pendingSignIn?.takeIf { it.connection == connection.id } ?: return@LaunchedEffect
        val secret = PluginSignIn.returnSecret(from = event.uri, forAttempt = currentAttempt.id)
        if (secret != null) {
            val finishing = currentAttempt.copy(returnSecret = secret)
            signingIn = finishing
            model.keep(finishing)
            model.consumePluginReturn()
            completeSignIn(finishing, secret)
        }
    }

    DisposableEffect(lifecycleOwner, connection.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && signingIn != null && !working) {
                scope.launch { checkSignIn() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            waitingJob?.cancel()
        }
    }

    val statusText = remember(connection) {
        when (connection.health) {
            PluginConnection.Health.OK -> {
                val checked = connection.checkedAt
                if (checked != null) {
                    "Connected · checked ${formatCheckedRelative(checked)}"
                } else {
                    "Connected"
                }
            }
            else -> {
                val notice = connection.notice
                if (notice != null) "${notice.title} ${notice.hint}" else "Connected"
            }
        }
    }

    val accountLabel = remember(signingIn, accountUnknown, account) {
        when {
            signingIn != null -> "Checking sign-in…"
            accountUnknown -> "Sign-in status unavailable"
            account == PluginAccount.CONNECTED -> "Connected"
            account == PluginAccount.NEEDS_SIGN_IN_AGAIN -> "Sign in again needed"
            account == PluginAccount.NOT_CONNECTED -> "Not connected"
            else -> "Checking sign-in…"
        }
    }

    val actionsBlock: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .alpha(if (working) 0.5f else 1f)
                    .border(1.dp, HitoColors.Line, CircleShape)
                    .clickable(
                        enabled = !working,
                        role = Role.Button,
                        onClick = { scope.launch { checkConnection() } }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (working) "Checking…" else "Check connection",
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Text
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .alpha(if (working) 0.5f else 1f)
                    .border(1.dp, Color(0xFF5A3A32), CircleShape)
                    .clickable(
                        enabled = !working,
                        role = Role.Button,
                        onClick = { confirmingRemove = true }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Disconnect",
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Danger
                )
            }
            Text(
                text = "Disconnecting leaves your library and playlists as they are.",
                style = HitoTypography.small,
                color = HitoColors.Quiet,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = HitoColors.Ground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!isLargeFont) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HitoColors.Ground)
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp, bottom = 16.dp)
                ) {
                    actionsBlock()
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PluginTile(name = connection.name, size = 56.dp)
                Column {
                    Text(
                        text = connection.name,
                        style = HitoTypography.title,
                        color = HitoColors.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    Row(
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val healthOk = connection.health == PluginConnection.Health.OK
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .then(
                                    if (healthOk) {
                                        Modifier.background(HitoColors.Soft)
                                    } else {
                                        Modifier.border(1.5.dp, HitoColors.Warning, CircleShape)
                                    }
                                )
                        )
                        Text(
                            text = statusText,
                            style = HitoTypography.small,
                            color = if (healthOk) HitoColors.Soft else HitoColors.Warning
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HitoColors.Field)
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                capabilities.forEachIndexed { index, name ->
                    if (index > 0) {
                        HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .padding(vertical = 10.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = name,
                            style = HitoTypography.bodyStrong,
                            color = HitoColors.Text
                        )
                        Text(
                            text = capabilityDescriptions[name] ?: "",
                            style = HitoTypography.small,
                            color = HitoColors.Quiet
                        )
                    }
                }

                if (connection.signsIn) {
                    if (capabilities.isNotEmpty()) {
                        HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Account sign-in",
                                style = HitoTypography.bodyStrong,
                                color = HitoColors.Text
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val connected = account == PluginAccount.CONNECTED
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .then(
                                            if (connected) {
                                                Modifier.background(HitoColors.Soft)
                                            } else {
                                                Modifier.border(1.5.dp, HitoColors.Warning, CircleShape)
                                            }
                                        )
                                )
                                Text(
                                    text = accountLabel,
                                    style = HitoTypography.small,
                                    color = if (connected) HitoColors.Quiet else HitoColors.Warning
                                )
                            }
                        }

                        val currentApi = api
                        when {
                            account == PluginAccount.CONNECTED -> {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(CircleShape)
                                        .alpha(if (working) 0.5f else 1f)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(
                                            enabled = !working,
                                            role = Role.Button,
                                            onClick = { confirmingSignOut = true }
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Sign out",
                                        style = HitoTypography.smallStrong,
                                        color = HitoColors.Text
                                    )
                                }
                            }
                            signingIn != null -> {
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 40.dp)
                                            .clip(CircleShape)
                                            .border(1.dp, HitoColors.Line, CircleShape)
                                            .clickable(
                                                role = Role.Button,
                                                onClick = { scope.launch { checkSignIn() } }
                                            )
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Check again",
                                            style = HitoTypography.smallStrong,
                                            color = HitoColors.Text
                                        )
                                    }
                                    Text(
                                        text = "Stop waiting",
                                        style = HitoTypography.smallStrong,
                                        color = HitoColors.Focus,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 32.dp)
                                            .clickable(
                                                role = Role.Button,
                                                onClick = { finishSignIn(null) }
                                            )
                                            .padding(vertical = 6.dp)
                                    )
                                }
                            }
                            onlyOnTheWeb && currentApi != null -> {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClick = {
                                                val webUrl = PluginSignIn.webSettings(currentApi.address).toString()
                                                runCatching {
                                                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(webUrl))
                                                }
                                            }
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Connect on the web",
                                        style = HitoTypography.smallStrong,
                                        color = HitoColors.Text
                                    )
                                }
                            }
                            accountUnknown -> {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, HitoColors.Line, CircleShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClick = { scope.launch { loadAccount() } }
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Check again",
                                        style = HitoTypography.smallStrong,
                                        color = HitoColors.Text
                                    )
                                }
                            }
                            account == PluginAccount.NOT_CONNECTED || account == PluginAccount.NEEDS_SIGN_IN_AGAIN -> {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(CircleShape)
                                        .alpha(if (working) 0.5f else 1f)
                                        .background(HitoColors.Accent)
                                        .clickable(
                                            enabled = !working,
                                            role = Role.Button,
                                            onClick = { scope.launch { startSignIn() } }
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (account == PluginAccount.NOT_CONNECTED) "Connect" else "Reconnect",
                                        style = HitoTypography.smallStrong,
                                        color = HitoColors.OnAccent
                                    )
                                }
                            }
                        }
                    }
                }

                val currentReview = review
                if (currentReview != null) {
                    HorizontalDivider(thickness = 1.dp, color = HitoColors.BarLine)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (currentReview.wants.isEmpty()) {
                                    "New permissions"
                                } else {
                                    currentReview.wants.joinToString(", ")
                                },
                                style = HitoTypography.bodyStrong,
                                color = HitoColors.Text
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .border(1.5.dp, HitoColors.Warning, CircleShape)
                                )
                                Text(
                                    text = "Wants to add · off until you accept",
                                    style = HitoTypography.smallStrong,
                                    color = HitoColors.Warning
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(CircleShape)
                                .background(HitoColors.Accent)
                                .clickable(role = Role.Button, onClick = { confirmingReview = true })
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Review",
                                style = HitoTypography.smallStrong,
                                color = HitoColors.OnAccent
                            )
                        }
                    }
                }
            }

            val currentProblem = problem
            if (currentProblem != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF2A1B17))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Canvas(modifier = Modifier.size(10.dp)) {
                        drawCircle(
                            color = Color(0xFFF0A08C),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(1.5.dp.toPx(), 1.5.dp.toPx()),
                                    0f
                                )
                            )
                        )
                    }
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = Color(0xFFF6D3CA)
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

            if (isLargeFont) {
                Spacer(modifier = Modifier.size(8.dp))
                actionsBlock()
            }
        }
    }

    if (confirmingSignOut) {
        AlertDialog(
            onDismissRequest = { confirmingSignOut = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Sign out of ${connection.name}?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "Hito stops using your ${connection.name} account. The plugin stays connected.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingSignOut = false
                        scope.launch { signOutPlugin() }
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

    val pendingReview = review
    if (confirmingReview && pendingReview != null) {
        val label = if (pendingReview.wants.isEmpty()) {
            "new permissions"
        } else {
            pendingReview.wants.joinToString(", ").lowercase()
        }
        AlertDialog(
            onDismissRequest = { confirmingReview = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Let ${connection.name} add $label?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "Hito starts using ${connection.name} for this as soon as you accept. You can disconnect the plugin at any time.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingReview = false
                        scope.launch { checkConnection(acceptDigest = pendingReview.digest) }
                    }
                ) {
                    Text("Accept", color = HitoColors.Focus, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingReview = false }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }

    if (confirmingRemove) {
        AlertDialog(
            onDismissRequest = { confirmingRemove = false },
            containerColor = HitoColors.Field,
            titleContentColor = HitoColors.Text,
            textContentColor = HitoColors.Soft,
            title = {
                Text(
                    text = "Disconnect ${connection.name}?",
                    style = HitoTypography.heading
                )
            },
            text = {
                Text(
                    text = "Its saved token is cleared. Your library, playlists and saved copies stay. Tracks that only play from ${connection.name} will show No source.",
                    style = HitoTypography.small
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingRemove = false
                        scope.launch { removePlugin() }
                    }
                ) {
                    Text("Disconnect", color = HitoColors.Danger, style = HitoTypography.smallStrong)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemove = false }) {
                    Text("Cancel", color = HitoColors.Soft, style = HitoTypography.smallMedium)
                }
            }
        )
    }
}

private fun formatCheckedRelative(checked: Instant, now: Instant = Instant.now()): String {
    val seconds = Duration.between(checked, now).seconds.coerceAtLeast(0L)
    if (seconds < 60L) return "just now"
    val minutes = seconds / 60L
    if (minutes < 60L) return "$minutes ${if (minutes == 1L) "minute" else "minutes"} ago"
    val hours = minutes / 60L
    if (hours < 24L) return "$hours ${if (hours == 1L) "hour" else "hours"} ago"
    val days = hours / 24L
    return "$days ${if (days == 1L) "day" else "days"} ago"
}
