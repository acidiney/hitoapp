package app.hito.android.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.AddressLine
import app.hito.android.ui.components.AlertBanner
import app.hito.android.ui.components.FieldBox
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.PasswordField
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.connection.ServerAddress
import app.hito.kit.profile.PasswordRule
import app.hito.kit.session.AccountSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun UsernameField(
    username: String,
    onUsernameChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onNext: () -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }

    FieldBox(
        label = "Username",
        focused = focused,
        modifier = modifier
    ) {
        BasicTextField(
            value = username,
            onValueChange = onUsernameChange,
            enabled = enabled,
            singleLine = true,
            textStyle = HitoTypography.body.copy(color = HitoColors.Text),
            cursorBrush = SolidColor(HitoColors.Focus),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next
            ),
            keyboardActions = KeyboardActions(onNext = { onNext() }),
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 44.dp)
                .padding(end = 12.dp)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = "Username" },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    innerTextField()
                }
            }
        )
    }
}

@Composable
fun SetupScreen(address: ServerAddress) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val usernameFocus = remember { FocusRequester() }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun submit() {
        problem = null
        if (username.isEmpty()) {
            usernameFocus.requestFocus()
            return
        }
        val ruleProblem = PasswordRule.problem(password)
        if (ruleProblem != null) {
            problem = ruleProblem
            return
        }
        focusManager.clearFocus()
        working = true
        scope.launch {
            try {
                model.createAdministrator(address = address, username = username, password = password)
            } catch (_: AccountSession.Problem.AlreadySetUp) {
                model.alreadySetUp(address)
            } catch (error: AccountSession.Problem.Refused) {
                problem = error.messageText
            } catch (error: AccountSession.Problem.TooManyAttempts) {
                problem = error.messageText
            } catch (error: CancellationException) {
                throw error
            } catch (_: AccountSession.Problem.Certificate) {
                problem = "The certificate for ${address.host} can't be checked, so Hito won't send your password there."
            } catch (_: Throwable) {
                problem = "Can't reach ${address.origin}. Check that Hito is running and that this device is on the same network."
            } finally {
                working = false
            }
        }
    }

    LaunchedEffect(Unit) {
        usernameFocus.requestFocus()
    }

    HitoScreen {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HitoHeading(title = "Set up Hito")
            Text(
                text = "This server has no accounts yet. The first one becomes the administrator and can add other people.",
                style = HitoTypography.body,
                color = HitoColors.Soft
            )
            AddressLine(text = address.origin)
        }
        UsernameField(
            username = username,
            onUsernameChange = { username = it },
            enabled = !working,
            modifier = Modifier.focusRequester(usernameFocus),
            onNext = { focusManager.moveFocus(FocusDirection.Down) }
        )
        PasswordField(
            password = password,
            onPasswordChange = { password = it },
            hint = PasswordRule.progress(password),
            onSubmit = { if (!working) submit() }
        )
        problem?.let { AlertBanner(lines = listOf(it)) }
        PrimaryButton(
            title = "Create administrator",
            busyTitle = "Creating…",
            busy = working,
            enabled = !working,
            onClick = { submit() }
        )
        TextAction(
            title = "Change server",
            onClick = { if (!working) model.changeServer() }
        )
    }
}
