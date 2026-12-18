package app.hito.android.ui.onboarding

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.core.ServerStore
import app.hito.android.ui.components.AlertBanner
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.PasswordField
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.connection.ServerAddress
import app.hito.kit.session.AccountSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SignInScreen(address: ServerAddress, reason: String?) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val usernameFocus = remember { FocusRequester() }

    var username by remember(address) { mutableStateOf("") }
    var password by remember(address) { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var problem by remember(address) { mutableStateOf<String?>(null) }
    var unreachable by remember(address) { mutableStateOf(false) }
    var anotherAccount by remember(address) { mutableStateOf(false) }

    val remembered = if (anotherAccount) null else model.remembered(on = address)

    fun submit() {
        if (username.isEmpty() || password.isEmpty()) {
            if (username.isEmpty()) {
                usernameFocus.requestFocus()
            }
            return
        }
        problem = null
        unreachable = false
        focusManager.clearFocus()
        working = true
        scope.launch {
            try {
                model.signIn(address = address, username = username, password = password)
            } catch (_: AccountSession.Problem.WrongCredentials) {
                problem = "Wrong username or password."
                password = ""
            } catch (error: AccountSession.Problem.TooManyAttempts) {
                problem = error.messageText
            } catch (error: AccountSession.Problem.Refused) {
                problem = error.messageText
            } catch (_: ServerStore.SessionNotKept) {
                problem = "This phone couldn't keep you signed in. Try again."
            } catch (error: CancellationException) {
                throw error
            } catch (_: AccountSession.Problem.Certificate) {
                problem = "The certificate for ${address.host} can't be checked, so Hito won't send your password there."
            } catch (_: Throwable) {
                unreachable = true
                problem = "Can't reach ${address.origin}. Check that Hito is running and that this device is on the same network."
            } finally {
                working = false
            }
        }
    }

    LaunchedEffect(address) {
        username = model.remembered(on = address)?.username ?: ""
        if (username.isEmpty()) {
            usernameFocus.requestFocus()
        }
    }

    val addressSuffix = when {
        working -> " · signing in…"
        unreachable -> " · no answer"
        else -> ""
    }

    HitoScreen(gap = 56.dp) {
        HitoHeading(
            title = if (remembered == null) "Sign in" else "Welcome back",
            address = address.origin + addressSuffix
        )
        if (reason != null && problem == null) {
            Text(
                text = reason,
                style = HitoTypography.body,
                color = HitoColors.Soft
            )
        }
        val rememberedUsername = remembered?.username
        if (remembered != null && rememberedUsername != null) {
            AccountBadge(
                name = remembered.displayName ?: rememberedUsername,
                admin = remembered.admin ?: false
            )
        } else {
            UsernameField(
                username = username,
                onUsernameChange = { username = it },
                enabled = !working,
                modifier = Modifier.focusRequester(usernameFocus),
                onNext = { focusManager.moveFocus(FocusDirection.Down) }
            )
        }
        PasswordField(
            password = password,
            onPasswordChange = { password = it },
            onSubmit = { if (!working) submit() }
        )
        problem?.let { AlertBanner(lines = listOf(it)) }
        PrimaryButton(
            title = if (unreachable) "Try again" else "Sign in",
            busyTitle = "Signing in…",
            busy = working,
            enabled = !working,
            onClick = { submit() }
        )
        Text(
            text = "Forgot your password? Ask whoever runs this server to set a new one.",
            style = HitoTypography.small,
            color = HitoColors.Quiet
        )
        if (remembered != null) {
            TextAction(title = "Use another account") {
                if (!working) {
                    anotherAccount = true
                    username = ""
                    password = ""
                    problem = null
                }
            }
            TextAction(title = "Forget me on this device") {
                if (!working) {
                    model.forgetMe(on = address)
                    anotherAccount = true
                    username = ""
                    password = ""
                }
            }
        }
        TextAction(title = "Change server") {
            if (!working) model.changeServer()
        }
    }
}
