package app.hito.android.ui.root

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import app.hito.android.core.AppModel
import app.hito.android.core.LocalAppModel
import app.hito.android.core.LocalHitoApi
import app.hito.android.core.LocalHitoPlayer
import app.hito.android.core.LocalReduceMotion
import app.hito.android.ui.onboarding.ChooseLibraryScreen
import app.hito.android.ui.onboarding.ConnectingScreen
import app.hito.android.ui.onboarding.LockScreen
import app.hito.android.ui.onboarding.NotEncryptedScreen
import app.hito.android.ui.onboarding.ServerAddressScreen
import app.hito.android.ui.onboarding.SetupScreen
import app.hito.android.ui.onboarding.SignInScreen
import app.hito.android.ui.onboarding.UnreachableScreen
import app.hito.android.ui.theme.HitoColors
import androidx.compose.runtime.CompositionLocalProvider

@Composable
fun RootScreen() {
    val model = LocalAppModel.current
    val step by model.step.collectAsState()
    val api by model.api.collectAsState()
    val player by model.player.collectAsState()
    val reduceMotion = LocalReduceMotion.current

    LaunchedEffect(Unit) {
        model.open()
    }

    val publicKey = publicTransitionKey(step)

    CompositionLocalProvider(
        LocalHitoApi provides api,
        LocalHitoPlayer provides player
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HitoColors.Ground)
        ) {
            if (publicKey != null) {
                if (reduceMotion) {
                    PublicStepContent(step)
                } else {
                    AnimatedContent(
                        targetState = publicKey to step,
                        transitionSpec = {
                            fadeIn(tween(200)) togetherWith fadeOut(tween(200))
                        },
                        contentKey = { it.first },
                        label = "rootPublicTransition"
                    ) { (_, currentStep) ->
                        PublicStepContent(currentStep)
                    }
                }
            } else {
                when (val current = step) {
                    AppModel.Step.Opening -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(HitoColors.Ground)
                        )
                    }
                    is AppModel.Step.Connecting -> ConnectingScreen(address = current.address)
                    is AppModel.Step.Locked -> LockScreen(address = current.address, user = current.user)
                    is AppModel.Step.SignedIn -> MainScreen(address = current.address, user = current.user)
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(HitoColors.Ground)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicStepContent(step: AppModel.Step) {
    when (step) {
        AppModel.Step.Choose -> ChooseLibraryScreen()
        AppModel.Step.Address -> ServerAddressScreen()
        is AppModel.Step.Unencrypted -> NotEncryptedScreen(found = step.found)
        is AppModel.Step.CreateAdministrator -> SetupScreen(address = step.address)
        is AppModel.Step.SignIn -> SignInScreen(address = step.address, reason = step.reason)
        is AppModel.Step.Unreachable -> UnreachableScreen(address = step.address)
        else -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(HitoColors.Ground)
            )
        }
    }
}

private fun publicTransitionKey(step: AppModel.Step): String? = when (step) {
    AppModel.Step.Choose -> "choose"
    AppModel.Step.Address -> "address"
    is AppModel.Step.Unencrypted -> "unencrypted"
    is AppModel.Step.CreateAdministrator -> "setup"
    is AppModel.Step.SignIn -> "sign-in"
    is AppModel.Step.Unreachable -> "unreachable"
    else -> null
}
