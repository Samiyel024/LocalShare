package com.example.data.model

import androidx.annotation.Keep

enum class TransferDirection {
    SEND,
    RECEIVE
}

enum class TransferStatus {
    QUEUED,
    CONNECTING,
    WAITING_APPROVAL,
    TRANSFERRING,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED,
    PAUSED
}

enum class ContentType {
    TEXT,
    LINK,
    IMAGE,
    VIDEO,
    DOCUMENT,
    ARCHIVE,
    AUDIO,
    OTHER
}

enum class PairStatus {
    UNPAIRED,
    PENDING_OUTGOING,
    PENDING_INCOMING,
    PAIRED,
    TRUSTED,
    REJECTED
}

@Keep
data class Device(
    val id: String,
    val name: String,
    val ip: String,
    val port: Int = 53317,
    val isHotspotHost: Boolean = false,
    val pairStatus: PairStatus = PairStatus.UNPAIRED,
    val isTrusted: Boolean = false,
    val lastSeen: Long = System.currentTimeMillis(),
    val avatarIndex: Int = 0
)

@Keep
data class TransferItem(
    val id: String,
    val transferId: String,
    val direction: TransferDirection,
    val targetDeviceId: String,
    val targetDeviceName: String,
    val targetDeviceIp: String,
    val contentType: ContentType,
    val contentName: String,
    val contentUriOrPath: String,
    val sizeBytes: Long,
    val bytesTransferred: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val sha256: String = "",
    val textPayload: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (sizeBytes > 0) (bytesTransferred.toFloat() / sizeBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val formattedSize: String
        get() = formatFileSize(sizeBytes)

    val formattedSpeed: String
        get() = if (speedBytesPerSec > 0) "${formatFileSize(speedBytesPerSec)}/s" else ""

    companion object {
        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB", "TB")
            val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
            val index = digitGroups.coerceIn(0, units.size - 1)
            val value = bytes / Math.pow(1024.0, index.toDouble())
            return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
        }
    }
}

@Keep
data class IncomingPairRequest(
    val requestId: String,
    val deviceId: String,
    val deviceName: String,
    val deviceIp: String,
    val pinCode: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Keep
data class OutgoingPairRequest(
    val device: Device,
    val pinCode: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Keep
data class IncomingTransferOffer(
    val offerId: String,
    val transferId: String,
    val senderDeviceId: String,
    val senderDeviceName: String,
    val senderDeviceIp: String,
    val contentType: ContentType,
    val contentName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String,
    val textPayload: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Keep
data class NetworkInfo(
    val isConnected: Boolean = false,
    val isWifi: Boolean = false,
    val isHotspot: Boolean = false,
    val localIp: String = "127.0.0.1",
    val networkName: String = "Offline"
)
