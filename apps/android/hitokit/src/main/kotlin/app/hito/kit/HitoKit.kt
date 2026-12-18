package app.hito.kit

import kotlinx.serialization.Serializable

@Serializable
data class HitoKitBuild(
    val name: String,
    val callbackScheme: String
)

object HitoKit {
    const val CALLBACK_SCHEME: String = "hito"

    fun buildInfo(): HitoKitBuild = HitoKitBuild(
        name = "HitoKit",
        callbackScheme = CALLBACK_SCHEME
    )
}
