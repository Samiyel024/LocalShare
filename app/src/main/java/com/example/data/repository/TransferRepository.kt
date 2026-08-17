package com.example.data.repository

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.local.AppDatabase
import com.example.data.local.TransferEntity
import com.example.data.model.ContentType
import com.example.data.model.Device
import com.example.data.model.IncomingTransferOffer
import com.example.data.model.TransferDirection
import com.example.data.model.TransferItem
import com.example.data.model.TransferOfferMessage
import com.example.data.model.TransferStatus
import com.example.data.network.LocalHttpClient
import com.example.data.network.NetworkUtils
import com.example.data.network.SecurityUtils
import com.example.service.TransferForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TransferRepository(
    private val context: Context,
    private val appDatabase: AppDatabase,
    private val preferencesRepository: PreferencesRepository
) {
    private val TAG = "TransferRepository"
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val transferDao = appDatabase.transferDao()
    private val httpClient = LocalHttpClient(context)

    // In-memory active transfer progress tracker
    private val _liveTransfers = MutableStateFlow<Map<String, TransferItem>>(emptyMap())
    val liveTransfers: StateFlow<List<TransferItem>> = _liveTransfers.map { it.values.toList() }
        .stateIn(scope, SharingStarted.Lazily, emptyList())

    // All transfers history from Room DB
    val allTransfersHistory = transferDao.getAllTransfers().map { list ->
        list.map { it.toDomain() }
    }

    private val _incomingOffer = MutableStateFlow<IncomingTransferOffer?>(null)
    val incomingTransferOffer: StateFlow<IncomingTransferOffer?> = _incomingOffer.asStateFlow()

    private val offerCallbacks = ConcurrentHashMap<String, (Boolean) -> Unit>()

    fun onIncomingOffer(offer: IncomingTransferOffer, onResult: (Boolean) -> Unit) {
        offerCallbacks[offer.offerId] = onResult
        _incomingOffer.value = offer
        try {
            TransferForegroundService.notifyIncomingOffer(
                context,
                offer.senderDeviceName,
                offer.contentName
            )
        } catch (e: Exception) {}
    }

    fun onOfferAutoAccepted(offer: IncomingTransferOffer) {
        val item = TransferItem(
            id = UUID.randomUUID().toString(),
            transferId = offer.transferId,
            direction = TransferDirection.RECEIVE,
            targetDeviceId = offer.senderDeviceId,
            targetDeviceName = offer.senderDeviceName,
            targetDeviceIp = offer.senderDeviceIp,
            contentType = offer.contentType,
            contentName = offer.contentName,
            contentUriOrPath = "",
            sizeBytes = offer.sizeBytes,
            bytesTransferred = 0L,
            status = TransferStatus.TRANSFERRING,
            sha256 = offer.sha256,
            textPayload = offer.textPayload,
            timestamp = System.currentTimeMillis()
        )
        upsertTransfer(item)
        updateForegroundService(item)
    }

    fun respondToOffer(offerId: String, accept: Boolean) {
        val callback = offerCallbacks.remove(offerId)
        callback?.invoke(accept)
        if (_incomingOffer.value?.offerId == offerId) {
            val offer = _incomingOffer.value
            _incomingOffer.value = null

            if (accept && offer != null) {
                // Register incoming transfer in memory & database
                val item = TransferItem(
                    id = UUID.randomUUID().toString(),
                    transferId = offer.transferId,
                    direction = TransferDirection.RECEIVE,
                    targetDeviceId = offer.senderDeviceId,
                    targetDeviceName = offer.senderDeviceName,
                    targetDeviceIp = offer.senderDeviceIp,
                    contentType = offer.contentType,
                    contentName = offer.contentName,
                    contentUriOrPath = "",
                    sizeBytes = offer.sizeBytes,
                    bytesTransferred = 0L,
                    status = TransferStatus.TRANSFERRING,
                    sha256 = offer.sha256,
                    textPayload = offer.textPayload,
                    timestamp = System.currentTimeMillis()
                )
                upsertTransfer(item)
                updateForegroundService(item)
            }
        }
    }

    suspend fun sendText(targetDevice: Device, text: String, isLink: Boolean = false): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            try {
                val myId = preferencesRepository.getDeviceId()
                val myName = preferencesRepository.getDeviceName()
                val transferId = UUID.randomUUID().toString()
                val contentType = if (isLink) ContentType.LINK else ContentType.TEXT
                val name = if (isLink) "Web Link" else "Text Note"
                val bytes = text.toByteArray(Charsets.UTF_8)

                val offer = TransferOfferMessage(
                    transferId = transferId,
                    senderDeviceId = myId,
                    senderDeviceName = myName,
                    contentType = contentType.name,
                    contentName = name,
                    sizeBytes = bytes.size.toLong(),
                    mimeType = if (isLink) "text/uri-list" else "text/plain",
                    sha256 = "",
                    textPayload = text
                )

                val item = TransferItem(
                    id = UUID.randomUUID().toString(),
                    transferId = transferId,
                    direction = TransferDirection.SEND,
                    targetDeviceId = targetDevice.id,
                    targetDeviceName = targetDevice.name,
                    targetDeviceIp = targetDevice.ip,
                    contentType = contentType,
                    contentName = name,
                    contentUriOrPath = "",
                    sizeBytes = bytes.size.toLong(),
                    bytesTransferred = 0L,
                    status = TransferStatus.CONNECTING,
                    sha256 = "",
                    textPayload = text,
                    timestamp = System.currentTimeMillis()
                )
                upsertTransfer(item)

                val offerResp = httpClient.sendTransferOffer(targetDevice.ip, targetDevice.port, offer)
                if (offerResp != null && (offerResp.status == "ACCEPTED" || offerResp.status == "AUTO_ACCEPTED")) {
                    upsertTransfer(item.copy(status = TransferStatus.TRANSFERRING))

                    val result = httpClient.streamData(targetDevice.ip, targetDevice.port, item) { sent, total, speed ->
                        upsertTransfer(item.copy(bytesTransferred = sent, speedBytesPerSec = speed, status = TransferStatus.TRANSFERRING))
                    }

                    if (result.isSuccess) {
                        upsertTransfer(item.copy(bytesTransferred = bytes.size.toLong(), status = TransferStatus.COMPLETED))
                        Result.success(true)
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Transfer failed"
                        upsertTransfer(item.copy(status = TransferStatus.FAILED, errorMessage = err))
                        Result.failure(Exception(err))
                    }
                } else {
                    val reason = offerResp?.reason ?: "Receiver rejected or timed out"
                    upsertTransfer(item.copy(status = TransferStatus.FAILED, errorMessage = reason))
                    Result.failure(Exception(reason))
                }
            } catch (e: Exception) {
                Log.e(TAG, "sendText error: ${e.message}")
                Result.failure(e)
            }
        }
    }

    suspend fun sendFile(targetDevice: Device, uri: Uri): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            try {
                val myId = preferencesRepository.getDeviceId()
                val myName = preferencesRepository.getDeviceName()
                val fileDetails = getFileDetails(uri)
                val transferId = UUID.randomUUID().toString()

                val item = TransferItem(
                    id = UUID.randomUUID().toString(),
                    transferId = transferId,
                    direction = TransferDirection.SEND,
                    targetDeviceId = targetDevice.id,
                    targetDeviceName = targetDevice.name,
                    targetDeviceIp = targetDevice.ip,
                    contentType = fileDetails.contentType,
                    contentName = fileDetails.name,
                    contentUriOrPath = uri.toString(),
                    sizeBytes = fileDetails.size,
                    bytesTransferred = 0L,
                    status = TransferStatus.CONNECTING,
                    sha256 = "",
                    timestamp = System.currentTimeMillis()
                )
                upsertTransfer(item)
                updateForegroundService(item)

                val offer = TransferOfferMessage(
                    transferId = transferId,
                    senderDeviceId = myId,
                    senderDeviceName = myName,
                    contentType = fileDetails.contentType.name,
                    contentName = fileDetails.name,
                    sizeBytes = fileDetails.size,
                    mimeType = fileDetails.mimeType,
                    sha256 = ""
                )

                val offerResp = httpClient.sendTransferOffer(targetDevice.ip, targetDevice.port, offer)
                if (offerResp != null && (offerResp.status == "ACCEPTED" || offerResp.status == "AUTO_ACCEPTED")) {
                    upsertTransfer(item.copy(status = TransferStatus.TRANSFERRING))

                    val result = httpClient.streamData(targetDevice.ip, targetDevice.port, item) { sent, total, speed ->
                        val currentItem = item.copy(
                            bytesTransferred = sent,
                            speedBytesPerSec = speed,
                            status = if (sent >= total && total > 0) TransferStatus.VERIFYING else TransferStatus.TRANSFERRING
                        )
                        upsertTransfer(currentItem)
                        updateForegroundService(currentItem)
                    }

                    if (result.isSuccess) {
                        val completedItem = item.copy(
                            bytesTransferred = fileDetails.size,
                            status = TransferStatus.COMPLETED
                        )
                        upsertTransfer(completedItem)
                        updateForegroundService(completedItem)
                        Result.success(true)
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Transfer failed"
                        val failedItem = item.copy(status = TransferStatus.FAILED, errorMessage = err)
                        upsertTransfer(failedItem)
                        updateForegroundService(failedItem)
                        Result.failure(Exception(err))
                    }
                } else {
                    val reason = offerResp?.reason ?: "Receiver declined the file transfer"
                    val failedItem = item.copy(status = TransferStatus.FAILED, errorMessage = reason)
                    upsertTransfer(failedItem)
                    updateForegroundService(failedItem)
                    Result.failure(Exception(reason))
                }
            } catch (e: Exception) {
                Log.e(TAG, "sendFile error: ${e.message}")
                Result.failure(e)
            }
        }
    }

    suspend fun sendMultipleFiles(targetDevice: Device, uris: List<Uri>): Int {
        var successCount = 0
        for (uri in uris) {
            val res = sendFile(targetDevice, uri)
            if (res.isSuccess) successCount++
        }
        return successCount
    }

    fun onServerTransferProgress(transferId: String, bytes: Long, total: Long, speed: Long) {
        val current = _liveTransfers.value[transferId] ?: return
        val updated = current.copy(
            bytesTransferred = bytes,
            speedBytesPerSec = speed,
            status = if (bytes >= total && total > 0) TransferStatus.VERIFYING else TransferStatus.TRANSFERRING
        )
        upsertTransfer(updated)
        updateForegroundService(updated)
    }

    fun onServerTransferCompleted(transferId: String, file: File?, text: String?, cType: ContentType) {
        val current = _liveTransfers.value[transferId]
        val completed = if (current != null) {
            current.copy(
                contentUriOrPath = file?.absolutePath ?: "",
                textPayload = text ?: current.textPayload,
                bytesTransferred = current.sizeBytes,
                status = TransferStatus.COMPLETED
            )
        } else {
            TransferItem(
                id = UUID.randomUUID().toString(),
                transferId = transferId,
                direction = TransferDirection.RECEIVE,
                targetDeviceId = "",
                targetDeviceName = "Nearby Device",
                targetDeviceIp = "",
                contentType = cType,
                contentName = file?.name ?: if (cType == ContentType.LINK) "Received Link" else "Received Text",
                contentUriOrPath = file?.absolutePath ?: "",
                sizeBytes = file?.length() ?: text?.length?.toLong() ?: 0L,
                bytesTransferred = file?.length() ?: text?.length?.toLong() ?: 0L,
                status = TransferStatus.COMPLETED,
                textPayload = text
            )
        }
        upsertTransfer(completed)
        updateForegroundService(completed)
    }

    fun onServerTransferFailed(transferId: String, error: String) {
        val current = _liveTransfers.value[transferId] ?: return
        val failed = current.copy(status = TransferStatus.FAILED, errorMessage = error)
        upsertTransfer(failed)
        updateForegroundService(failed)
    }

    fun cancelTransfer(transferId: String) {
        httpClient.cancel(transferId)
        val current = _liveTransfers.value[transferId] ?: return
        val cancelled = current.copy(status = TransferStatus.CANCELLED)
        upsertTransfer(cancelled)
        updateForegroundService(cancelled)
    }

    fun copyToClipboard(text: String, label: String = "Text") {
        try {
            Handler(Looper.getMainLooper()).post {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = ClipData.newPlainText(label, text)
                clipboard?.setPrimaryClip(clip)
                Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy to clipboard: ${e.message}")
        }
    }

    fun openReceivedFile(item: TransferItem) {
        try {
            if (item.contentType == ContentType.LINK) {
                val rawUrl = item.textPayload?.takeIf { it.isNotBlank() } ?: item.contentName
                var url = rawUrl.trim()
                if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                    url = "https://$url"
                }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            }

            if (item.contentType == ContentType.TEXT) {
                val text = item.textPayload?.takeIf { it.isNotBlank() } ?: item.contentName
                copyToClipboard(text, "Text Message")
                return
            }

            val uriOrPath = item.contentUriOrPath
            if (uriOrPath.isEmpty()) {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, "No file path available", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val (openUri, mimeType) = if (uriOrPath.startsWith("content://")) {
                val u = Uri.parse(uriOrPath)
                val m = context.contentResolver.getType(u) ?: getMimeTypeFromExtension(item.contentName)
                Pair(u, m)
            } else {
                val file = File(uriOrPath)
                if (!file.exists()) {
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(context, "File not found: ${file.name}", Toast.LENGTH_SHORT).show()
                    }
                    return
                }
                val u = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val m = context.contentResolver.getType(u) ?: getMimeTypeFromExtension(file.name)
                Pair(u, m)
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(openUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot open item: ${e.message}", e)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Cannot open: ${e.localizedMessage ?: "No compatible app found"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun shareReceivedItem(item: TransferItem) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (item.contentType == ContentType.TEXT || item.contentType == ContentType.LINK) {
                    val shareText = item.textPayload?.takeIf { it.isNotBlank() } ?: item.contentName
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareText)
                    if (item.contentType == ContentType.LINK) {
                        putExtra(Intent.EXTRA_SUBJECT, "Shared Link")
                    }
                } else if (item.contentUriOrPath.isNotEmpty()) {
                    val uriOrPath = item.contentUriOrPath
                    if (uriOrPath.startsWith("content://")) {
                        val uri = Uri.parse(uriOrPath)
                        val mime = context.contentResolver.getType(uri) ?: getMimeTypeFromExtension(item.contentName)
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } else {
                        val file = File(uriOrPath)
                        if (file.exists()) {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val mime = getMimeTypeFromExtension(file.name)
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } else {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, item.contentName)
                        }
                    }
                } else {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, item.textPayload ?: item.contentName)
                }
            }
            val chooser = Intent.createChooser(intent, "Share via").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share item: ${e.message}", e)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Cannot share: ${e.localizedMessage ?: "Unknown error"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    suspend fun clearHistory() {
        transferDao.clearAll()
    }

    suspend fun deleteHistoryItem(id: String) {
        transferDao.deleteTransfer(id)
    }

    private fun upsertTransfer(item: TransferItem) {
        val map = _liveTransfers.value.toMutableMap()
        map[item.transferId] = item
        _liveTransfers.value = map

        scope.launch {
            transferDao.insertTransfer(TransferEntity.fromDomain(item))
        }
    }

    private fun updateForegroundService(item: TransferItem) {
        try {
            // Text and link transfers are instant (under 10ms); skip foreground service to avoid lifecycle race conditions
            val isInstantPayload = item.contentType == ContentType.TEXT || item.contentType == ContentType.LINK

            if (!isInstantPayload && (item.status == TransferStatus.TRANSFERRING || item.status == TransferStatus.CONNECTING)) {
                val speedText = if (item.speedBytesPerSec > 0) NetworkUtils.formatSpeed(item.speedBytesPerSec) else ""
                TransferForegroundService.startService(
                    context,
                    item.contentName,
                    item.progress,
                    item.direction == TransferDirection.SEND,
                    speedText
                )
            } else if (item.status == TransferStatus.COMPLETED) {
                val hasOtherActive = _liveTransfers.value.values.any {
                    it.transferId != item.transferId &&
                    (it.status == TransferStatus.TRANSFERRING || it.status == TransferStatus.CONNECTING)
                }
                if (!hasOtherActive) {
                    TransferForegroundService.stopService(context)
                }

                val prefix = if (item.direction == TransferDirection.SEND) "Sent" else "Received"
                val contentDesc = if (isInstantPayload) (item.textPayload?.take(50) ?: item.contentName) else item.contentName
                TransferForegroundService.notifyTransferCompleted(
                    context,
                    "$prefix: $contentDesc",
                    "Transfer completed successfully",
                    true
                )
            } else if (item.status == TransferStatus.FAILED) {
                val hasOtherActive = _liveTransfers.value.values.any {
                    it.transferId != item.transferId &&
                    (it.status == TransferStatus.TRANSFERRING || it.status == TransferStatus.CONNECTING)
                }
                if (!hasOtherActive) {
                    TransferForegroundService.stopService(context)
                }

                TransferForegroundService.notifyTransferCompleted(
                    context,
                    "Transfer Failed",
                    item.errorMessage ?: "Failed to transfer ${item.contentName}",
                    false
                )
            }
        } catch (e: Exception) {
            // Ignore foreground service starting errors if app in background
        }
    }

    private data class FileInfo(val name: String, val size: Long, val mimeType: String, val contentType: ContentType)

    private fun getFileDetails(uri: Uri): FileInfo {
        var name = "file_${System.currentTimeMillis()}"
        var size = 0L
        var mime = context.contentResolver.getType(uri) ?: "application/octet-stream"

        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) name = cursor.getString(nameIndex) ?: name
                    if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val contentType = categorizeContentType(name, mime)
        return FileInfo(name, size, mime, contentType)
    }

    private fun categorizeContentType(name: String, mime: String): ContentType {
        val lowerName = name.lowercase()
        return when {
            mime.startsWith("image/") || lowerName.endsWith(".jpg") || lowerName.endsWith(".png") || lowerName.endsWith(".webp") || lowerName.endsWith(".gif") -> ContentType.IMAGE
            mime.startsWith("video/") || lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") || lowerName.endsWith(".webm") || lowerName.endsWith(".mov") -> ContentType.VIDEO
            mime.startsWith("audio/") || lowerName.endsWith(".mp3") || lowerName.endsWith(".wav") || lowerName.endsWith(".m4a") || lowerName.endsWith(".flac") -> ContentType.AUDIO
            lowerName.endsWith(".zip") || lowerName.endsWith(".rar") || lowerName.endsWith(".7z") || lowerName.endsWith(".tar") || lowerName.endsWith(".gz") -> ContentType.ARCHIVE
            lowerName.endsWith(".pdf") || lowerName.endsWith(".doc") || lowerName.endsWith(".docx") || lowerName.endsWith(".xls") || lowerName.endsWith(".xlsx") || lowerName.endsWith(".ppt") || lowerName.endsWith(".pptx") || lowerName.endsWith(".txt") -> ContentType.DOCUMENT
            else -> ContentType.OTHER
        }
    }

    private fun getMimeTypeFromExtension(fileName: String): String {
        val ext = fileName.substringAfterLast(".", "").lowercase()
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
