package app.hito.android.ui.onboarding

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.connection.FoundServer

@Composable
fun NotEncryptedScreen(found: FoundServer) {
    val model = LocalAppModel.current

    HitoScreen {
        TextAction(
            title = "Change address",
            icon = "chevron-left",
            color = HitoColors.Soft
        ) {
            model.changeAddress()
        }
        HitoHeading(
            title = "This connection is not encrypted",
            address = found.address.origin
        )
        Text(
            text = "Anyone on the same network could read what you send, including your password.",
            style = HitoTypography.body,
            color = HitoColors.Soft
        )
        Text(
            text = "That is fine at home or inside a VPN. Don't use it over the open internet.",
            style = HitoTypography.body,
            color = HitoColors.Soft
        )
        PrimaryButton(title = "Connect anyway") {
            model.connectAnyway(found)
        }
    }
}
