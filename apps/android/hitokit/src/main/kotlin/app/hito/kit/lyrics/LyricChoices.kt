package app.hito.kit.lyrics

import app.hito.kit.api.HitoAPI
import app.hito.kit.playback.KeyValueStore
import app.hito.kit.playback.SourceAttachment
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

class LyricChoices(private val api: HitoAPI) {
    @Serializable(with = SelectorSerializer::class)
    sealed interface Selector {
        data class Observation(val id: String) : Selector
        data class Identity(val id: String, val revision: Int) : Selector
    }

    internal object SelectorSerializer : KSerializer<Selector> {
        @Serializable
        private data class Wire(
            val kind: String,
            @SerialName("observation_id") val observationId: String? = null,
            @SerialName("identity_id") val identityId: String? = null,
            @SerialName("identity_revision") val identityRevision: Int? = null
        )

        override val descriptor: SerialDescriptor = Wire.serializer().descriptor

        override fun deserialize(decoder: Decoder): Selector {
            val wire = decoder.decodeSerializableValue(Wire.serializer())
            return if (wire.kind == "identity") {
                Selector.Identity(
                    id = requireNotNull(wire.identityId),
                    revision = requireNotNull(wire.identityRevision)
                )
            } else {
                Selector.Observation(id = requireNotNull(wire.observationId))
            }
        }

        override fun serialize(encoder: Encoder, value: Selector) {
            val wire = when (value) {
                is Selector.Observation -> Wire(kind = "observation", observationId = value.id)
                is Selector.Identity -> Wire(
                    kind = "identity",
                    identityId = value.id,
                    identityRevision = value.revision
                )
            }
            encoder.encodeSerializableValue(Wire.serializer(), wire)
        }
    }

    @Serializable
    data class Identity(
        val label: String,
        @SerialName("installation_revision") val installationRevision: Int,
        val selectable: Boolean,
        val selector: Selector
    ) {
        val id: String
            get() = when (val current = selector) {
                is Selector.Observation -> "observation:${current.id}"
                is Selector.Identity -> "identity:${current.id}"
            }

        val removable: Boolean
            get() = selector is Selector.Identity

        val origin: String
            get() = if (removable) "Chosen by you" else "From this track's details"

        val identityId: String?
            get() = (selector as? Selector.Identity)?.id
    }

    @Serializable
    data class Service(
        @SerialName("installation_id") val installationId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        val label: String
    ) {
        val id: String
            get() = installationId
    }

    @Serializable
    data class Match(
        val id: String,
        val title: String,
        val artist: String,
        @SerialName("duration_ms") val durationMs: Int? = null,
        internal val release: Release? = null
    ) {
        @Serializable
        data class Release(val title: String)

        val album: String?
            get() = release?.title
    }

    data class Review(
        val stamp: String,
        val match: Match
    )

    @Serializable
    internal data class ListWire<Item>(val items: List<Item>)

    @Serializable
    internal data class ReviewWire(
        @SerialName("review_stamp") val reviewStamp: String,
        val candidate: Match
    )

    @Serializable
    internal data class Read(
        @SerialName("installation_revision") val installationRevision: Int,
        val selector: Selector
    )

    @Serializable
    internal data class Search(
        @SerialName("installation_id") val installationId: String,
        @SerialName("installation_revision") val installationRevision: Int,
        val query: String
    )

    @Serializable
    internal data class Keep(
        val candidate: SourceAttachment.Candidate,
        @SerialName("review_stamp") val reviewStamp: String
    )

    @Serializable
    internal data class Lookup(
        val status: String,
        val label: String? = null,
        val document: Document? = null
    ) {
        @Serializable
        data class Document(val lyrics: Body? = null)

        @Serializable
        data class Body(
            val lines: List<Timed>? = null,
            val content: Content? = null
        )

        @Serializable
        data class Timed(
            @SerialName("start_ms") val startMs: Int,
            @SerialName("end_ms") val endMs: Int,
            val text: String
        )

        @Serializable
        data class Anchored(
            @SerialName("start_ms") val startMs: Int,
            val text: String
        )

        @Serializable(with = ContentSerializer::class)
        sealed interface Content {
            data class Plain(val lines: List<String>) : Content
            data class AnchoredLines(val lines: List<Anchored>) : Content
        }

        internal object ContentSerializer : KSerializer<Content> {
            @Serializable
            private data class KindProbe(val kind: String)

            @Serializable
            private data class PlainWire(val lines: List<String>)

            @Serializable
            private data class AnchoredWire(val lines: List<Anchored>)

            override val descriptor: SerialDescriptor = KindProbe.serializer().descriptor

            override fun deserialize(decoder: Decoder): Content {
                val jsonDecoder = decoder as kotlinx.serialization.json.JsonDecoder
                val element = jsonDecoder.decodeJsonElement()
                val probe = jsonDecoder.json.decodeFromJsonElement(KindProbe.serializer(), element)
                return if (probe.kind == "anchored") {
                    Content.AnchoredLines(jsonDecoder.json.decodeFromJsonElement(AnchoredWire.serializer(), element).lines)
                } else {
                    Content.Plain(jsonDecoder.json.decodeFromJsonElement(PlainWire.serializer(), element).lines)
                }
            }

            override fun serialize(encoder: Encoder, value: Content) {
                throw UnsupportedOperationException()
            }
        }
    }

    @Serializable
    internal class Empty

    suspend fun identities(recording: String): List<Identity> =
        api.get<ListWire<Identity>>(listOf("api", "v1", "recordings", recording, "lyrics", "identities")).items

    suspend fun read(recording: String, identity: Identity): LyricsResult {
        val lookup = api.post<Read, Lookup>(
            listOf("api", "v1", "recordings", recording, "lyrics", "identities", "read"),
            Read(installationRevision = identity.installationRevision, selector = identity.selector)
        )
        return result(lookup, label = identity.label)
    }

    suspend fun services(recording: String): List<Service> =
        api.get<ListWire<Service>>(listOf("api", "v1", "recordings", recording, "lyrics", "services")).items

    suspend fun search(recording: String, service: Service, query: String): List<Match> =
        api.post<Search, ListWire<Match>>(
            listOf("api", "v1", "recordings", recording, "lyrics", "candidates"),
            Search(
                installationId = service.installationId,
                installationRevision = service.installationRevision,
                query = query
            )
        ).items

    suspend fun review(recording: String, service: Service, match: Match): Review {
        val wire = api.post<SourceAttachment.Candidate, ReviewWire>(
            listOf("api", "v1", "recordings", recording, "lyrics", "identities", "review"),
            candidate(service, match)
        )
        return Review(stamp = wire.reviewStamp, match = wire.candidate)
    }

    suspend fun keep(recording: String, service: Service, match: Match, stamp: String): Identity =
        api.post(
            listOf("api", "v1", "recordings", recording, "lyrics", "identities"),
            Keep(candidate = candidate(service, match), reviewStamp = stamp)
        )

    suspend fun remove(recording: String, identity: String) {
        api.delete<Unit>(listOf("api", "v1", "recordings", recording, "lyrics", "identities", identity))
    }

    suspend fun automatic(recording: String): LyricsResult {
        val lookup = api.post<Empty, Lookup>(
            listOf("api", "v1", "recordings", recording, "lyrics", "automatic"),
            Empty()
        )
        return result(lookup, label = lookup.label ?: "")
    }

    suspend fun best(recording: String, automatic: Boolean): LyricsResult {
        val found = identities(recording).filter { it.selectable }
        val pick = found.firstOrNull { it.removable } ?: found.firstOrNull()
        if (pick != null) {
            val res = read(recording, pick)
            if (res != LyricsResult.None) return res
        }
        return if (automatic) automatic(recording) else LyricsResult.None
    }

    companion object {
        internal fun candidate(service: Service, match: Match): SourceAttachment.Candidate =
            SourceAttachment.Candidate(
                installationId = service.installationId,
                installationRevision = service.installationRevision,
                providerRecordingId = match.id
            )

        internal fun result(lookup: Lookup, label: String): LyricsResult {
            val body = lookup.document?.lyrics
            if (!lookup.status.startsWith("ready") || body == null) return LyricsResult.None
            val lines = when {
                body.lines != null -> body.lines.map {
                    LyricLine(
                        start = it.startMs.toDouble() / 1000.0,
                        end = it.endMs.toDouble() / 1000.0,
                        text = it.text
                    )
                }
                body.content is Lookup.Content.AnchoredLines -> body.content.lines.mapIndexed { index, line ->
                    val next = if (index + 1 < body.content.lines.size) {
                        body.content.lines[index + 1].startMs.toDouble() / 1000.0
                    } else {
                        Double.POSITIVE_INFINITY
                    }
                    LyricLine(
                        start = line.startMs.toDouble() / 1000.0,
                        end = next,
                        text = line.text
                    )
                }
                body.content is Lookup.Content.Plain -> lines(plain = body.content.lines)
                else -> emptyList()
            }
            return if (lines.isEmpty()) LyricsResult.None else LyricsResult.Lines(lines, from = label)
        }

        fun lines(plain: List<String>): List<LyricLine> =
            plain.map { LyricLine(start = -1.0, end = -1.0, text = it) }

        internal fun automaticKey(account: String): String = "app.hito.lyrics-auto.$account"

        fun automaticEnabled(store: KeyValueStore, account: String): Boolean =
            store.getString(automaticKey(account)) != "off"

        fun setAutomatic(on: Boolean, store: KeyValueStore, account: String) {
            store.putString(automaticKey(account), if (on) "on" else "off")
        }

        fun clearAccountPreferences(store: KeyValueStore, account: String) {
            store.remove(automaticKey(account))
        }
    }
}
