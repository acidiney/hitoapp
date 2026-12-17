package app.hito.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.hito.android.ui.components.HitoHeading
import app.hito.android.ui.components.HitoScreen
import app.hito.android.ui.theme.HitoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HitoTheme {
                HitoScreen {
                    HitoHeading(title = "Hito")
                }
            }
        }
    }
}
