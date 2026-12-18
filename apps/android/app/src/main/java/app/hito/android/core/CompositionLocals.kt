package app.hito.android.core

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import app.hito.android.player.HitoPlayer
import app.hito.kit.api.HitoAPI

val LocalAppModel: ProvidableCompositionLocal<AppModel> =
    staticCompositionLocalOf { error("AppModel not provided") }

val LocalHitoApi: ProvidableCompositionLocal<HitoAPI?> =
    staticCompositionLocalOf { null }

val LocalHitoPlayer: ProvidableCompositionLocal<HitoPlayer?> =
    staticCompositionLocalOf { null }

val LocalArtworkLoader: ProvidableCompositionLocal<ArtworkLoader> =
    staticCompositionLocalOf { error("ArtworkLoader not provided") }

val LocalNavigator: ProvidableCompositionLocal<HitoNavigator> =
    staticCompositionLocalOf { error("HitoNavigator not provided") }
