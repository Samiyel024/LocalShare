package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.ContentType
import com.example.data.model.TransferDirection
import com.example.data.model.TransferItem
import com.example.data.model.TransferStatus

@Entity(tableName = "transfers")
data class TransferEntity(
    @PrimaryKey val id: String,
    val transferId: String,
    val direction: String, // SEND, RECEIVE
    val targetDeviceId: String,
    val targetDeviceName: String,
    val targetDeviceIp: String,
    val contentType: String,
    val contentName: String,
    val contentUriOrPath: String,
    val sizeBytes: Long,
    val bytesTransferred: Long,
    val status: String,
    val sha256: String,
    val textPayload: String?,
    val timestamp: Long,
    val errorMessage: String?
) {
    fun toDomain(): TransferItem {
        return TransferItem(
            id = id,
            transferId = transferId,
            direction = try { TransferDirection.valueOf(direction) } catch (e: Exception) { TransferDirection.SEND },
            targetDeviceId = targetDeviceId,
            targetDeviceName = targetDeviceName,
            targetDeviceIp = targetDeviceIp,
            contentType = try { ContentType.valueOf(contentType) } catch (e: Exception) { ContentType.OTHER },
            contentName = contentName,
            contentUriOrPath = contentUriOrPath,
            sizeBytes = sizeBytes,
            bytesTransferred = bytesTransferred,
            status = try { TransferStatus.valueOf(status) } catch (e: Exception) { TransferStatus.COMPLETED },
            sha256 = sha256,
            textPayload = textPayload,
            timestamp = timestamp,
            errorMessage = errorMessage
        )
    }

    companion object {
        fun fromDomain(item: TransferItem): TransferEntity {
            return TransferEntity(
                id = item.id,
                transferId = item.transferId,
                direction = item.direction.name,
                targetDeviceId = item.targetDeviceId,
                targetDeviceName = item.targetDeviceName,
                targetDeviceIp = item.targetDeviceIp,
                contentType = item.contentType.name,
                contentName = item.contentName,
                contentUriOrPath = item.contentUriOrPath,
                sizeBytes = item.sizeBytes,
                bytesTransferred = item.bytesTransferred,
                status = item.status.name,
                sha256 = item.sha256,
                textPayload = item.textPayload,
                timestamp = item.timestamp,
                errorMessage = item.errorMessage
            )
        }
    }
}

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val ip: String,
    val port: Int,
    val isTrusted: Boolean,
    val lastSeen: Long,
    val avatarIndex: Int
)
