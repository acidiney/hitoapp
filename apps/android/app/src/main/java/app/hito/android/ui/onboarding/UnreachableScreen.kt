package app.hito.android.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.connection.ServerAddress

@Composable
fun UnreachableScreen(address: ServerAddress) {
    val model = LocalAppModel.current

    HitoScreen {
        HitoHeading(
            title = "Can't reach your server",
            address = "${address.origin} · no answer"
        )
        Text(
            text = "Check that this device is on the same network or VPN as the server.",
            style = HitoTypography.body,
            color = HitoColors.Soft
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = HitoColors.Quiet,
                strokeWidth = 2.dp
            )
            Text(
                text = "Trying again every ten seconds.",
                style = HitoTypography.small,
                color = HitoColors.Quiet
            )
        }
        TextAction(title = "Change server") {
            model.changeServer()
        }
    }
}
