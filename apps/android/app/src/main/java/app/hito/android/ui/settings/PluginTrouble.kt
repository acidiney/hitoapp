package app.hito.android.ui.settings

import app.hito.kit.api.HitoAPI

object PluginTrouble {
    fun message(error: Throwable, otherwise: String): String {
        if (error is HitoAPI.Problem.CredentialsRequired) {
            return "${HitoAPI.Problem.CREDENTIALS_MESSAGE} Open Plugins to sign in again."
        }
        return otherwise
    }
}
