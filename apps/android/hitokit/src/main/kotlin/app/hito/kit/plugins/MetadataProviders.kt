package app.hito.kit.plugins

import app.hito.kit.api.HitoAPI
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

class MetadataProviders(
    private val api: HitoAPI
) {
    sealed class Problem : Exception() {
        data object Changed : Problem()
    }

    @Serializable(with = ProviderSerializer::class)
    sealed class Provider {
        data object MusicBrainz : Provider()
        data class Plugin(val id: String) : Provider()

        fun label(connections: List<PluginConnection>): String = when (this) {
            MusicBrainz -> "MusicBrainz"
            is Plugin -> connections
                .firstOrNull { it.id == id && "catalog" in it.capabilities }
                ?.name
                ?: "Unavailable saved provider"
        }

        fun detail(connections: List<PluginConnection>): String = when (this) {
            MusicBrainz -> "Built in"
            is Plugin -> if (connections.any { it.id == id && "catalog" in it.capabilities }) {
                "Plugin · connected"
            } else {
                "Plugin · not connected"
            }
        }
    }

    @Serializable
    private data class WireProvider(
        val kind: String,
        @SerialName("installation_id")
        val installationId: String? = null
    )

    internal object ProviderSerializer : KSerializer<Provider> {
        override val descriptor: SerialDescriptor = WireProvider.serializer().descriptor

        override fun serialize(encoder: Encoder, value: Provider) {
            val wire = when (value) {
                Provider.MusicBrainz -> WireProvider(kind = "builtin_musicbrainz")
                is Provider.Plugin -> WireProvider(kind = "http_plugin", installationId = value.id)
            }
            encoder.encodeSerializableValue(WireProvider.serializer(), wire)
        }

        override fun deserialize(decoder: Decoder): Provider {
            val wire = decoder.decodeSerializableValue(WireProvider.serializer())
            return if (wire.kind == "http_plugin" && wire.installationId != null) {
                Provider.Plugin(wire.installationId)
            } else {
                Provider.MusicBrainz
            }
        }
    }

    @Serializable
    data class Preferences(
        val revision: Int,
        var enabled: Boolean,
        var providers: List<Provider>
    ) {
        val canAdd: Boolean
            get() = providers.size < MOST

        fun available(connections: List<PluginConnection>): List<Provider> {
            val options = listOf(Provider.MusicBrainz) +
                connections.filter { "catalog" in it.capabilities }.map { Provider.Plugin(it.id) }
            return options.filter { it !in providers }
        }

        fun move(provider: Provider, byOffset: Int) {
            val index = providers.indexOf(provider)
            if (index < 0) return
            val target = index + byOffset
            if (target !in providers.indices) return
            val mutable = providers.toMutableList()
            val tmp = mutable[index]
            mutable[index] = mutable[target]
            mutable[target] = tmp
            providers = mutable
        }

        companion object {
            const val MOST: Int = 8
        }
    }

    suspend fun load(): Preferences =
        api.get(listOf("api", "v1", "metadata", "settings"))

    suspend fun save(preferences: Preferences): Preferences =
        try {
            api.put(listOf("api", "v1", "metadata", "settings"), preferences)
        } catch (error: HitoAPI.Problem.Refused) {
            if (error.status == 409) throw Problem.Changed
            throw error
        }
}
