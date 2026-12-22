package com.hamzah.blaze.transfer

import org.json.JSONArray
import org.json.JSONObject

const val TRANSFER_PROTOCOL_VERSION = 1
const val TRANSFER_CHUNK_SIZE = 2 * 1024 * 1024
const val TRANSFER_MAX_FILES = 500
const val TRANSFERRED_COLLECTION_ID = "transferred"
const val TRANSFERRED_DEFAULT_NAME = "Transferred files"

enum class TransferMode { SEND, RECEIVE }

enum class TransferSide { SENDER, RECEIVER }

enum class TransferPhase {
    CONNECTING,
    WAITING_APPROVAL,
    TRANSFERRING,
    PAUSED,
    RECONNECTING,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELED;

    val isActive: Boolean
        get() = this == CONNECTING ||
            this == WAITING_APPROVAL ||
            this == TRANSFERRING ||
            this == PAUSED ||
            this == RECONNECTING ||
            this == VERIFYING

    val isFinished: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELED
}

data class TransferFileSpec(
    val id: String,
    val name: String,
    val size: Long,
    val mime: String,
    val lastModified: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("size", size)
        put("mime", mime)
        put("lastModified", lastModified)
    }

    companion object {
        fun fromJson(obj: JSONObject): TransferFileSpec? {
            val id = obj.optString("id").takeIf { it.length in 1..80 } ?: return null
            val rawName = obj.optString("name")
            if (rawName.isBlank()) return null
            val size = obj.optLong("size", -1L)
            if (size < 0L) return null
            val mime = obj.optString("mime").take(120)
            val modified = obj.optLong("lastModified", 0L)
            return TransferFileSpec(
                id = id,
                name = TransferProtocol.safeDisplayName(rawName),
                size = size,
                mime = mime,
                lastModified = modified
            )
        }
    }
}

data class QrEndpoint(
    val host: String,
    val port: Int,
    val fingerprint: String,
    val name: String,
    val model: String
)

data class NearbyDevice(
    val fingerprint: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
    val trusted: Boolean = false
) {
    fun toEndpoint(): QrEndpoint = QrEndpoint(
        host = host,
        port = port,
        fingerprint = fingerprint,
        name = name,
        model = model
    )
}

data class TransferPeer(
    val fingerprint: String,
    val name: String,
    val model: String,
    val lastSeen: Long
)

data class PendingIncoming(
    val id: String,
    val transferKey: String,
    val senderName: String,
    val senderModel: String,
    val senderFingerprint: String,
    val trusted: Boolean,
    val code: String,
    val files: List<TransferFileSpec>,
    val totalBytes: Long,
    val createdAt: Long = System.currentTimeMillis()
)

data class TransferFileUi(
    val name: String,
    val mime: String,
    val size: Long,
    val transferred: Long,
    val done: Boolean
)

data class TransferSessionUi(
    val id: String,
    val side: TransferSide,
    val peerName: String,
    val peerModel: String,
    val peerFingerprint: String,
    val phase: TransferPhase,
    val verificationCode: String? = null,
    val files: List<TransferFileUi> = emptyList(),
    val totalBytes: Long = 0L,
    val transferredBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val errorKey: String? = null,
    val savedNames: List<String> = emptyList(),
    val savedFolders: List<String> = emptyList(),
    val trustedPeer: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) {
            if (phase == TransferPhase.COMPLETED) 1f else 0f
        } else {
            (transferredBytes.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
        }
}

data class TransferUiState(
    val receiveReady: Boolean = false,
    val receiverEndpoint: QrEndpoint? = null,
    val receiveErrorKey: String? = null,
    val nearbyDevices: List<NearbyDevice> = emptyList(),
    val scanning: Boolean = false,
    val outgoing: TransferSessionUi? = null,
    val incomingPending: List<PendingIncoming> = emptyList(),
    val incomingActive: List<TransferSessionUi> = emptyList()
)

data class TransferSource(
    val spec: TransferFileSpec,
    val file: java.io.File
)

object TransferJson {
    fun filesToJson(files: List<TransferFileSpec>): JSONArray =
        JSONArray().apply { files.forEach { put(it.toJson()) } }

    fun filesFromJson(array: JSONArray?): List<TransferFileSpec>? {
        if (array == null) return null
        val out = ArrayList<TransferFileSpec>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: return null
            out += TransferFileSpec.fromJson(obj) ?: return null
        }
        return out
    }
}
