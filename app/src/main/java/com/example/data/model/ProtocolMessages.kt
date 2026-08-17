package com.example.data.model

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class HelloMessage(
    val type: String = "HELLO",
    val deviceId: String,
    val deviceName: String,
    val port: Int = 53317,
    val avatarIndex: Int = 0,
    val appVersion: String = "1.0"
)

@JsonClass(generateAdapter = true)
data class HelloResponse(
    val status: String = "OK",
    val deviceId: String,
    val deviceName: String,
    val port: Int = 53317,
    val avatarIndex: Int = 0
)

@JsonClass(generateAdapter = true)
data class PairRequestMessage(
    val type: String = "PAIR_REQUEST",
    val requestId: String,
    val deviceId: String,
    val deviceName: String,
    val pinCode: String
)

@JsonClass(generateAdapter = true)
data class PairResponseMessage(
    val requestId: String,
    val status: String, // ACCEPTED, REJECTED
    val deviceId: String,
    val deviceName: String
)

@JsonClass(generateAdapter = true)
data class TransferOfferMessage(
    val type: String = "TRANSFER_OFFER",
    val transferId: String,
    val senderDeviceId: String,
    val senderDeviceName: String,
    val contentType: String, // TEXT, LINK, IMAGE, VIDEO, DOCUMENT, ARCHIVE, OTHER
    val contentName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256: String,
    val textPayload: String? = null
)

@JsonClass(generateAdapter = true)
data class TransferOfferResponse(
    val transferId: String,
    val status: String, // ACCEPTED, REJECTED, AUTO_ACCEPTED
    val offset: Long = 0L,
    val reason: String? = null
)

@JsonClass(generateAdapter = true)
data class TransferStatusMessage(
    val transferId: String,
    val status: String, // PROGRESS, COMPLETE, FAILED, CANCELLED
    val bytesTransferred: Long = 0L,
    val sha256Verified: Boolean = false,
    val error: String? = null
)
