package app.hito.android

import android.app.Application
import app.hito.android.core.AppModel
import app.hito.android.core.ArtworkLoader
import app.hito.kit.connection.ServerConnection

class HitoApplication : Application() {
    lateinit var appModel: AppModel
        private set

    lateinit var artworkLoader: ArtworkLoader
        private set

    override fun onCreate() {
        super.onCreate()
        val version = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "0"
        ServerConnection.configureUserAgent(version)
        appModel = AppModel(this)
        artworkLoader = ArtworkLoader(this) { appModel.api.value }
    }
}
