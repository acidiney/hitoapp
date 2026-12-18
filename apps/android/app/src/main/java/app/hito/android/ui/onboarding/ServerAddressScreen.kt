package app.hito.android.ui.onboarding

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.core.RecentServer
import app.hito.android.ui.components.AlertBanner
import app.hito.android.ui.components.FieldBox
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.connection.ServerConnection
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ServerAddressScreen() {
    val model = LocalAppModel.current
    val recent by model.recent.collectAsState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val addressFocus = remember { FocusRequester() }

    var input by remember { mutableStateOf("") }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchAttempt by remember { mutableStateOf(UUID.randomUUID()) }
    var looking by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var fieldProblem by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<List<String>>(emptyList()) }
    var canRetry by remember { mutableStateOf(false) }

    fun cancelSearch() {
        searchAttempt = UUID.randomUUID()
        searchJob?.cancel()
        searchJob = null
        model.cancelConnectionSearch()
        looking = false
    }

    fun connect() {
        fieldProblem = null
        problem = emptyList()
        canRetry = false
        val typed = try {
            ServerAddressInput.parse(input)
        } catch (_: Exception) {
            fieldProblem = "Type an address like hito.home:8080 or 192.168.1.20:8080."
            addressFocus.requestFocus()
            return
        }
        focusManager.clearFocus()
        looking = true
        val attempt = UUID.randomUUID()
        searchAttempt = attempt
        searchJob = scope.launch {
            try {
                model.find(typed)
            } catch (error: CancellationException) {
                if (searchAttempt == attempt) {
                    addressFocus.requestFocus()
                }
                throw error
            } catch (error: Throwable) {
                if (searchAttempt == attempt) {
                    problem = ConnectionMessage.lines(
                        error = error,
                        display = typed.display,
                        host = typed.candidates[0].host
                    )
                    canRetry = ConnectionMessage.canRetry(error)
                    addressFocus.requestFocus()
                }
            } finally {
                if (searchAttempt == attempt) {
                    looking = false
                    searchJob = null
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (recent.isEmpty()) {
            addressFocus.requestFocus()
        }
    }

    HitoScreen {
        TextAction(
            title = "Back",
            icon = "chevron-left",
            color = HitoColors.Soft
        ) {
            cancelSearch()
            model.backToChoice()
        }
        HitoHeading(title = "Connect to a server")
        FieldBox(
            label = "Server address",
            focused = focused,
            hint = fieldProblem
                ?: "The address you open in a browser. You can leave out http:// or https://."
        ) {
            BasicTextField(
                value = input,
                onValueChange = {
                    input = it
                    fieldProblem = null
                    problem = emptyList()
                    canRetry = false
                },
                enabled = !looking,
                singleLine = true,
                textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                cursorBrush = SolidColor(HitoColors.Focus),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { connect() }),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .padding(end = 12.dp)
                    .focusRequester(addressFocus)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = "Server address" },
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (input.isEmpty()) {
                            Text(
                                text = "hito.home:8080",
                                style = HitoTypography.body,
                                color = HitoColors.Missing
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
        if (problem.isNotEmpty()) {
            AlertBanner(lines = problem)
        }
        if (looking) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = HitoColors.Text,
                    strokeWidth = 2.dp
                )
                Text(
                    text = "Looking for Hito…",
                    style = HitoTypography.body,
                    color = HitoColors.Soft
                )
                Spacer(modifier = Modifier.weight(1f))
                TextAction(title = "Cancel") {
                    cancelSearch()
                }
            }
        } else {
            PrimaryButton(
                title = if (canRetry) "Try again" else "Connect",
                onClick = { connect() }
            )
        }
        if (recent.isNotEmpty() && !looking) {
            RecentServers(recent = recent)
        }
    }
}

object ConnectionMessage {
    fun lines(error: Throwable, display: String, host: String): List<String> =
        when (error) {
            is ServerConnection.Problem.NotHito ->
                listOf("$display answered, but it is not a Hito server.")
            is ServerConnection.Problem.Certificate -> listOf(
                "The certificate for $host can't be checked, so Hito won't send your password there.",
                "Give the server a certificate this device trusts, or use http:// inside your VPN."
            )
            is ServerConnection.Problem.NotReady ->
                listOf("$display is still starting. Try again in a moment.")
            is ServerConnection.Problem.ServerTooOld -> {
                val versionLabel = error.version?.let { "Hito $it" } ?: "an older Hito"
                listOf("This server runs $versionLabel, which is too old for this app. Update the server, or open it in a browser.")
            }
            is ServerConnection.Problem.AppTooOld ->
                listOf("This app is older than the server. Update the app.")
            else ->
                listOf("No answer from $display. Check the address, and that this device is on the same network or VPN.")
        }

    fun canRetry(error: Throwable): Boolean = when (error) {
        is ServerConnection.Problem.NotHito,
        is ServerConnection.Problem.Certificate,
        is ServerConnection.Problem.ServerTooOld,
        is ServerConnection.Problem.AppTooOld -> false
        else -> true
    }
}

@Composable
private fun RecentServers(recent: List<RecentServer>) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<List<String>>(emptyList()) }

    fun choose(server: RecentServer) {
        problem = emptyList()
        checking = server.id
        scope.launch {
            try {
                model.choose(server)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                problem = ConnectionMessage.lines(
                    error = error,
                    display = server.address.origin,
                    host = server.address.host
                )
            } finally {
                checking = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Recent",
            style = HitoTypography.smallStrong,
            color = HitoColors.Soft
        )
        recent.forEach { server ->
            val usedRelative = DateUtils.getRelativeTimeSpanString(
                server.usedEpochMillis,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            ).toString()
            val detail = listOfNotNull(server.username, "used $usedRelative")
                .joinToString(" · ")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clickable(
                            enabled = checking == null,
                            role = Role.Button,
                            onClick = { choose(server) }
                        )
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = server.address.origin,
                        style = HitoTypography.body,
                        color = HitoColors.Text
                    )
                    Text(
                        text = detail,
                        style = HitoTypography.small,
                        color = HitoColors.Quiet
                    )
                }
                if (checking == server.id) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = HitoColors.Text,
                        strokeWidth = 2.dp
                    )
                }
                TextAction(
                    title = "Forget",
                    modifier = Modifier.semantics {
                        contentDescription = "Forget ${server.address.origin}"
                    }
                ) {
                    model.forget(server)
                }
            }
        }
        if (problem.isNotEmpty()) {
            AlertBanner(lines = problem)
        }
    }
}
