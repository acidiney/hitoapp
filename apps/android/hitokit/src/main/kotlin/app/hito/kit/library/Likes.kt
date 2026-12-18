package app.hito.kit.library

import app.hito.kit.api.HitoAPI
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

class Likes(
    private val api: HitoAPI,
    private val device: String
) {
    sealed class Problem : Exception() {
        data object NotAcknowledged : Problem()
    }

    @Serializable
    internal data class Batch(
        @SerialName("device_id") val deviceId: String,
        val operations: List<Operation>
    )

    @Serializable
    internal data class Operation(
        val id: String,
        val action: Action
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    internal data class Action(
        @SerialName("recording_id") val recordingId: String,
        val liked: Boolean,
        @EncodeDefault val kind: String = "like_set"
    )

    @Serializable
    internal data class Receipt(
        val acknowledged: List<String>
    )

    suspend fun setLiked(recordingId: String, liked: Boolean) {
        val operation = UUID.randomUUID().toString().lowercase()
        val batch = Batch(
            deviceId = device,
            operations = listOf(
                Operation(
                    id = operation,
                    action = Action(recordingId = recordingId, liked = liked)
                )
            )
        )
        val receipt = api.post<Batch, Receipt>(listOf("api", "v1", "sync"), batch)
        if (receipt.acknowledged.none { it.lowercase() == operation }) {
            throw Problem.NotAcknowledged
        }
    }
}
