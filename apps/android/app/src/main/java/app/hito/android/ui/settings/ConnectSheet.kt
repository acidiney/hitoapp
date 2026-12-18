package app.hito.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.api.HitoAPI
import app.hito.kit.plugins.PluginOffer
import app.hito.kit.plugins.PluginPreview
import app.hito.kit.plugins.Plugins
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheet(
    offer: PluginOffer,
    onConnected: () -> Unit,
    onDismiss: () -> Unit
) {
    val model = LocalAppModel.current
    val api by model.api.collectAsState()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var token by remember(offer.id) { mutableStateOf("") }
    var preview by remember(offer.id) { mutableStateOf<PluginPreview?>(null) }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun explain(error: Throwable): String {
        return when (error) {
            is HitoAPI.Problem.SignedOut, is HitoAPI.Problem.Locked -> {
                model.handle(error)
                "Sign in again to connect ${offer.name}."
            }
            is HitoAPI.Problem.Refused -> when (error.status) {
                401, 403 -> "${offer.name} didn't accept that access key. Check it and try again."
                409 -> "${offer.name} changed on the server. Close this and try again."
                422 -> "${offer.name} isn't a plugin Hito can use. Nothing was connected."
                else -> "${offer.name} isn't connected. Try again."
            }
            is HitoAPI.Problem.Unexpected -> if (error.status == 502) {
                "${offer.name} didn't answer. Check that its service is running, then try again."
            } else {
                "${offer.name} isn't connected. Try again."
            }
            is HitoAPI.Problem.NoAnswer -> "${offer.name} didn't answer. Check that its service is running, then try again."
            else -> "${offer.name} isn't connected. Try again."
        }
    }

    suspend fun check() {
        val currentApi = api ?: return
        working = true
        problem = null
        try {
            preview = Plugins(currentApi).preview(offer, token = token)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            problem = explain(error)
        } finally {
            working = false
        }
    }

    suspend fun connect() {
        val currentApi = api ?: return
        val currentPreview = preview ?: return
        working = true
        problem = null
        try {
            Plugins(currentApi).connect(offer, token = token, digest = currentPreview.digest)
            onConnected()
            onDismiss()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            preview = null
            problem = explain(error)
        } finally {
            working = false
        }
    }

    val buttonLabel = if (working) {
        if (preview == null) "Checking…" else "Connecting…"
    } else {
        if (preview == null) "Check what it turns on" else "Connect"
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PluginTile(name = offer.name)
                Text(
                    text = "Connect ${offer.name}",
                    style = HitoTypography.pageTitle,
                    color = HitoColors.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Access key",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HitoColors.Ground)
                        .border(1.dp, HitoColors.Line, RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = token,
                        onValueChange = { next ->
                            token = next
                            preview = null
                            problem = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Access key" },
                        textStyle = HitoTypography.body.copy(color = HitoColors.Text),
                        singleLine = true,
                        cursorBrush = SolidColor(HitoColors.Focus),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (token.isEmpty()) {
                                    Text(
                                        text = "Only if ${offer.name} asks for one",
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

            val currentPreview = preview
            if (currentPreview != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(HitoColors.Raised)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val turnsOn = if (currentPreview.turnsOn.isEmpty()) {
                        "nothing Hito uses yet"
                    } else {
                        currentPreview.turnsOn.joinToString(", ")
                    }
                    Text(
                        text = "Turns on: $turnsOn",
                        style = HitoTypography.bodyMedium,
                        color = HitoColors.Text
                    )
                    if (currentPreview.signsIn) {
                        Text(
                            text = "It also signs in to your ${currentPreview.name} account. Do that from its page in Plugins after connecting.",
                            style = HitoTypography.small,
                            color = HitoColors.Soft
                        )
                    }
                    Text(
                        text = "Hito starts using ${currentPreview.name} for these as soon as you connect. You can disconnect it at any time.",
                        style = HitoTypography.small,
                        color = HitoColors.Soft
                    )
                }
            }

            val currentProblem = problem
            if (currentProblem != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF2A1B17))
                        .padding(12.dp)
                ) {
                    Text(
                        text = currentProblem,
                        style = HitoTypography.small,
                        color = Color(0xFFF6D3CA)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(CircleShape)
                    .alpha(if (working) 0.6f else 1f)
                    .background(HitoColors.Accent)
                    .clickable(
                        enabled = !working,
                        role = Role.Button,
                        onClick = {
                            scope.launch {
                                if (preview == null) check() else connect()
                            }
                        }
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = buttonLabel,
                    style = HitoTypography.bodyStrong,
                    color = HitoColors.OnAccent
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(CircleShape)
                    .border(1.dp, HitoColors.Line, CircleShape)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Cancel",
                    style = HitoTypography.bodyMedium,
                    color = HitoColors.Text
                )
            }
        }
    }
}
