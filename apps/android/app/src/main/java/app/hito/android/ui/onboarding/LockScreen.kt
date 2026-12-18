package app.hito.android.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.AlertBanner
import app.hito.android.ui.components.FieldBox
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.android.ui.theme.tnum
import app.hito.kit.connection.ServerAddress
import app.hito.kit.session.User
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AccountBadge(
    name: String,
    admin: Boolean,
    modifier: Modifier = Modifier,
    detail: String? = null
) {
    Row(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(HitoColors.Tile)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = name.take(1).uppercase(Locale.US),
                style = HitoTypography.badgeLetter,
                color = HitoColors.Soft
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = name,
                style = HitoTypography.bodyStrong,
                color = HitoColors.Text
            )
            Text(
                text = listOfNotNull(if (admin) "admin" else "member", detail).joinToString(" · "),
                style = HitoTypography.small,
                color = HitoColors.Quiet
            )
        }
    }
}

@Composable
fun LockScreen(address: ServerAddress, user: User) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val pinFocus = remember { FocusRequester() }

    var pin by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun unlock() {
        if (pin.isEmpty() || working) return
        problem = null
        working = true
        scope.launch {
            try {
                val done = model.unlock(pin)
                if (!done) {
                    problem = "Wrong PIN."
                    pin = ""
                    pinFocus.requestFocus()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                problem = "Can't reach ${address.origin}. Check that Hito is running and that this device is on the same network."
            } finally {
                working = false
            }
        }
    }

    LaunchedEffect(Unit) {
        pinFocus.requestFocus()
    }

    HitoScreen(gap = 56.dp) {
        HitoHeading(title = "Locked")
        AccountBadge(
            name = user.displayName ?: user.username,
            admin = user.admin,
            detail = "music stopped when this locked"
        )
        FieldBox(
            label = "PIN",
            focused = focused,
            hint = "4 to 8 digits. After 5 wrong tries you sign in with your password."
        ) {
            BasicTextField(
                value = pin,
                onValueChange = { next ->
                    pin = next.filter { it.isDigit() }.take(8)
                },
                enabled = !working,
                singleLine = true,
                textStyle = HitoTypography.pin.tnum().copy(
                    color = HitoColors.Text,
                    letterSpacing = 6.6.sp
                ),
                cursorBrush = SolidColor(HitoColors.Focus),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { unlock() }),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .padding(end = 12.dp)
                    .focusRequester(pinFocus)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = "PIN" },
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
        problem?.let { AlertBanner(lines = listOf(it)) }
        PrimaryButton(
            title = "Unlock",
            busyTitle = "Unlocking…",
            busy = working,
            enabled = !working,
            onClick = { unlock() }
        )
        TextAction(
            title = "Sign out",
            onClick = { if (!working) model.signOutWhileLocked() }
        )
    }
}
