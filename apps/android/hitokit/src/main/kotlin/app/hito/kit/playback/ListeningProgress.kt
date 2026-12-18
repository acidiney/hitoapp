package app.hito.kit.playback

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.HitoJson
import app.hito.kit.library.Likes
import app.hito.kit.media.AudiobookAnchor
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

class ListeningProgress(
    private val api: HitoAPI,
    private val device: String
) {
    @Serializable
    private data class Batch(
        @SerialName("device_id") val deviceId: String,
        val operations: List<Operation>
    )

    @Serializable
    private data class Operation(
        val id: String,
        val action: JsonElement
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class ChapterAction(
        @EncodeDefault val kind: String = "audiobook_chapter_set",
        val chapter: AudiobookAnchor
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class Action(
        @EncodeDefault val kind: String = "progress_set",
        @SerialName("recording_id") val recordingId: String,
        @SerialName("position_ms") val positionMs: Int,
        val speed: Double
    )

    @Serializable
    private data class Receipt(
        val acknowledged: List<String>
    )

    suspend fun save(
        recordingId: String,
        position: Double,
        speed: Double,
        chapter: AudiobookAnchor? = null
    ) {
        val operation = UUID.randomUUID().toString().lowercase()
        val action = Action(
            recordingId = recordingId,
            positionMs = floor(position * 1000.0).toInt(),
            speed = speed
        )
        val operations = mutableListOf(
            Operation(
                id = operation,
                action = HitoJson.encodeToJsonElement(Action.serializer(), action)
            )
        )
        if (chapter != null) {
            operations.add(
                Operation(
                    id = UUID.randomUUID().toString().lowercase(),
                    action = HitoJson.encodeToJsonElement(ChapterAction.serializer(), ChapterAction(chapter = chapter))
                )
            )
        }
        val receipt = api.post<Batch, Receipt>(
            listOf("api", "v1", "sync"),
            Batch(deviceId = device, operations = operations)
        )
        val acknowledged = receipt.acknowledged.map { it.lowercase() }.toSet()
        if (!operations.all { acknowledged.contains(it.id) }) {
            throw Likes.Problem.NotAcknowledged
        }
    }
}

class ProgressCheckpoint {
    private var saved: Double? = null
    private var finished: Boolean = false
    private var waitingForItem: Boolean = false

    val isFinished: Boolean
        get() = finished

    fun observe(position: Double): Double? {
        if (waitingForItem || finished || !position.isFinite() || abs(position - (saved ?: 0.0)) < EVERY) {
            return null
        }
        saved = position
        return position
    }

    fun settle(position: Double): Double? {
        if (waitingForItem || finished || !position.isFinite() || position <= 0.0 || position == saved) {
            return null
        }
        saved = position
        return position
    }

    fun finish(at: Double): Double? {
        if (waitingForItem || finished || !at.isFinite() || at <= 0.0) {
            return null
        }
        finished = true
        if (at == saved) return null
        saved = at
        return at
    }

    private fun restart() {
        saved = null
        finished = false
    }

    fun resume() {
        if (!finished) return
        restart()
    }

    fun presentedNewItem() {
        restart()
        waitingForItem = false
    }

    fun waitingForNewItem() {
        restart()
        waitingForItem = true
    }

    companion object {
        const val EVERY: Double = 10.0
    }
}
