package app.hito.android.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.hito.android.core.LocalAppModel
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.components.PrimaryButton
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography

@Composable
fun ChooseLibraryScreen() {
    val model = LocalAppModel.current
    var showingPrivacy by remember { mutableStateOf(false) }

    HitoScreen {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HitoHeading(title = "Welcome to Hito")
            Text(
                text = "Connect to a Hito server to listen to your music.",
                style = HitoTypography.body,
                color = HitoColors.Soft
            )
        }
        PrimaryButton(title = "Connect to a server") {
            model.chooseServer()
        }
        TextAction(title = "Privacy policy") {
            showingPrivacy = true
        }
    }

    if (showingPrivacy) {
        PrivacyPolicyScreen(onDismiss = { showingPrivacy = false })
    }
}
