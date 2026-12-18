package app.hito.android.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography
import app.hito.kit.connection.ServerAddress
import kotlinx.coroutines.delay

@Composable
fun ConnectingScreen(address: ServerAddress) {
    val model = LocalAppModel.current
    var slow by remember(address) { mutableStateOf(false) }

    LaunchedEffect(address) {
        slow = false
        delay(800L)
        slow = true
    }

    HitoScreen {
        if (slow) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = HitoColors.Text,
                    strokeWidth = 2.dp
                )
                Text(
                    text = "Connecting to ${address.origin}…",
                    style = HitoTypography.body,
                    color = HitoColors.Soft
                )
            }
            TextAction(title = "Change server") {
                model.changeServer()
            }
        }
    }
}
