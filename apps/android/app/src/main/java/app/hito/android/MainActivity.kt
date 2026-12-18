package app.hito.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalArtworkLoader
import app.hito.android.core.LocalReduceMotion
import app.hito.android.core.rememberReduceMotion
import app.hito.android.ui.root.RootScreen
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val appModel
        get() = (application as HitoApplication).appModel

    private val artworkLoader
        get() = (application as HitoApplication).artworkLoader

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(HitoColors.Ground.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(HitoColors.Bar.toArgb())
        )
        handleIntent(intent)
        setContent {
            val reduceMotion = rememberReduceMotion()
            val lifecycleOwner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        scope.launch {
                            appModel.checkLock()
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            HitoTheme {
                CompositionLocalProvider(
                    LocalAppModel provides appModel,
                    LocalArtworkLoader provides artworkLoader,
                    LocalReduceMotion provides reduceMotion
                ) {
                    RootScreen()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri = intent?.dataString ?: return
        appModel.handleDeepLink(uri)
    }
}
