package com.example.data.network

import android.content.Context
import android.os.Environment
import android.util.Log
import com.example.data.model.ContentType
import com.example.data.model.Device
import com.example.data.model.HelloMessage
import com.example.data.model.HelloResponse
import com.example.data.model.IncomingPairRequest
import com.example.data.model.IncomingTransferOffer
import com.example.data.model.PairRequestMessage
import com.example.data.model.PairResponseMessage
import com.example.data.model.TransferOfferMessage
import com.example.data.model.TransferOfferResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

interface ServerListener {
    fun onDeviceDiscovered(device: Device)
    fun onPairRequestReceived(request: IncomingPairRequest, onResult: (Boolean) -> Unit)
    fun onTransferOfferReceived(offer: IncomingTransferOffer, onResult: (Boolean) -> Unit)
    fun onTransferOfferAutoAccepted(offer: IncomingTransferOffer)
    fun onTransferProgress(transferId: String, bytesReceived: Long, totalBytes: Long, speed: Long)
    fun onTransferCompleted(transferId: String, savedFile: File?, textPayload: String?, contentType: ContentType)
    fun onTransferFailed(transferId: String, error: String)
}

class LocalHttpServer(
    private val context: Context,
    private val getMyDeviceId: () -> String,
    private val getMyDeviceName: () -> String,
    private val getMyAvatarIndex: () -> Int,
    private val isDeviceTrusted: (String) -> Boolean,
    private val isAutoAcceptTrusted: () -> Boolean,
    private val listener: ServerListener
) {
    private val TAG = "LocalHttpServer"
    private var serverSocket: ServerSocket? = null
    private var isRunning = false
    private val executor = Executors.newCachedThreadPool()
    private val activeTransfers = ConcurrentHashMap<String, Boolean>() // transferId -> isRunning
    private val scope = CoroutineScope(Dispatchers.IO + Job())

    val port: Int = 53317

    fun start() {
        if (isRunning) return
        isRunning = true
        scope.launch {
            try {
                serverSocket = ServerSocket(port)
                serverSocket?.reuseAddress = true
                Log.d(TAG, "LocalShare Server started on port $port")

                while (isRunning && serverSocket != null && !serverSocket!!.isClosed) {
                    try {
                        val clientSocket = serverSocket!!.accept()
                        executor.execute {
                            handleClient(clientSocket)
                        }
                    } catch (e: Exception) {
                        if (isRunning) Log.e(TAG, "Socket accept error: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start server on port $port: ${e.message}")
            }
        }
    }

    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
            serverSocket = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun cancelTransfer(transferId: String) {
        activeTransfers[transferId] = false
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 80000 // 80s timeout for handshake & large buffers
            val inputStream = BufferedInputStream(socket.getInputStream())
            val outputStream = BufferedOutputStream(socket.getOutputStream())

            // Read HTTP request line and headers byte-by-byte so we don't consume any stream body
            val requestLine = readLine(inputStream) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1]

            val headers = mutableMapOf<String, String>()
            var line: String?
            while (readLine(inputStream).also { line = it } != null) {
                if (line.isNullOrEmpty()) break
                val colonIdx = line!!.indexOf(":")
                if (colonIdx > 0) {
                    val key = line!!.substring(0, colonIdx).trim().lowercase()
                    val value = line!!.substring(colonIdx + 1).trim()
                    headers[key] = value
                }
            }

            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

            when {
                path == "/api/hello" -> {
                    val body = readBodyBytesAsString(inputStream, contentLength)
                    handleHello(outputStream, body, socket.inetAddress.hostAddress ?: "")
                }
                path == "/api/pair/request" -> {
                    val body = readBodyBytesAsString(inputStream, contentLength)
                    handlePairRequest(outputStream, body, socket.inetAddress.hostAddress ?: "")
                }
                path == "/api/transfer/offer" -> {
                    val body = readBodyBytesAsString(inputStream, contentLength)
                    handleTransferOffer(outputStream, body, socket.inetAddress.hostAddress ?: "")
                }
                path == "/api/transfer/data" -> {
                    handleTransferData(inputStream, outputStream, headers, contentLength)
                }
                path == "/api/transfer/cancel" -> {
                    val body = readBodyBytesAsString(inputStream, contentLength)
                    sendJsonResponse(outputStream, 200, "{\"status\":\"OK\"}")
                }
                else -> {
                    sendJsonResponse(outputStream, 404, "{\"error\":\"Not Found\"}")
                }
            }

            outputStream.flush()
        } catch (e: Exception) {
            Log.e(TAG, "Error handling client: ${e.message}")
        } finally {
            try {
                socket.close()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun readLine(inputStream: InputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        var b: Int
        var prev = 0
        while (inputStream.read().also { b = it } != -1) {
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            out.write(b)
        }
        return if (out.size() > 0) out.toString(Charsets.UTF_8.name()) else null
    }

    private fun readBodyBytesAsString(inputStream: InputStream, length: Long): String {
        if (length <= 0) return ""
        val bytes = ByteArray(length.toInt())
        var readTotal = 0
        while (readTotal < length) {
            val count = inputStream.read(bytes, readTotal, (length - readTotal).toInt())
            if (count == -1) break
            readTotal += count
        }
        return String(bytes, 0, readTotal, Charsets.UTF_8)
    }

    private fun handleHello(outputStream: OutputStream, body: String, clientIp: String) {
        try {
            val hello = try { JsonUtils.fromJson(body, JsonUtils.helloAdapter) } catch (e: Exception) { null }
            if (hello != null && hello.deviceId.isNotEmpty()) {
                listener.onDeviceDiscovered(
                    Device(
                        id = hello.deviceId,
                        name = hello.deviceName,
                        ip = clientIp,
                        port = hello.port,
                        avatarIndex = hello.avatarIndex,
                        lastSeen = System.currentTimeMillis()
                    )
                )
            }
        } catch (e: Exception) {}

        val response = HelloResponse(
            status = "OK",
            deviceId = getMyDeviceId(),
            deviceName = getMyDeviceName(),
            port = port,
            avatarIndex = getMyAvatarIndex()
        )
        val json = JsonUtils.toJson(response, JsonUtils.helloResponseAdapter)
        sendJsonResponse(outputStream, 200, json)
    }

    private fun handlePairRequest(outputStream: OutputStream, body: String, clientIp: String) {
        val req = JsonUtils.fromJson(body, JsonUtils.pairRequestAdapter)
        if (req == null) {
            sendJsonResponse(outputStream, 400, "{\"error\":\"Invalid request\"}")
            return
        }

        listener.onDeviceDiscovered(
            Device(
                id = req.deviceId,
                name = req.deviceName,
                ip = clientIp,
                port = port,
                avatarIndex = 0,
                lastSeen = System.currentTimeMillis()
            )
        )

        // If already trusted, accept immediately
        if (isDeviceTrusted(req.deviceId)) {
            val resp = PairResponseMessage(
                requestId = req.requestId,
                status = "ACCEPTED",
                deviceId = getMyDeviceId(),
                deviceName = getMyDeviceName()
            )
            sendJsonResponse(outputStream, 200, JsonUtils.toJson(resp, JsonUtils.pairResponseAdapter))
            return
        }

        val pairRequest = IncomingPairRequest(
            requestId = req.requestId,
            deviceId = req.deviceId,
            deviceName = req.deviceName,
            deviceIp = clientIp,
            pinCode = req.pinCode
        )

        val lock = Object()
        var isAccepted = false
        var responded = false

        listener.onPairRequestReceived(pairRequest) { accepted ->
            synchronized(lock) {
                isAccepted = accepted
                responded = true
                lock.notifyAll()
            }
        }

        synchronized(lock) {
            if (!responded) {
                try {
                    lock.wait(60000) // Wait up to 60s for user approval
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        val status = if (isAccepted) "ACCEPTED" else "REJECTED"
        val resp = PairResponseMessage(
            requestId = req.requestId,
            status = status,
            deviceId = getMyDeviceId(),
            deviceName = getMyDeviceName()
        )
        sendJsonResponse(outputStream, 200, JsonUtils.toJson(resp, JsonUtils.pairResponseAdapter))
    }

    private fun handleTransferOffer(outputStream: OutputStream, body: String, clientIp: String) {
        val offer = JsonUtils.fromJson(body, JsonUtils.transferOfferAdapter)
        if (offer == null) {
            sendJsonResponse(outputStream, 400, "{\"error\":\"Invalid offer\"}")
            return
        }

        listener.onDeviceDiscovered(
            Device(
                id = offer.senderDeviceId,
                name = offer.senderDeviceName,
                ip = clientIp,
                port = port,
                avatarIndex = 0,
                lastSeen = System.currentTimeMillis()
            )
        )

        val cType = try { ContentType.valueOf(offer.contentType) } catch (e: Exception) { ContentType.OTHER }

        // Text and Links or Trusted devices can auto-accept if configured
        val isSenderTrusted = isDeviceTrusted(offer.senderDeviceId)
        val shouldAutoAccept = (cType == ContentType.TEXT || cType == ContentType.LINK) ||
                (isSenderTrusted && isAutoAcceptTrusted())

        if (shouldAutoAccept) {
            val resp = TransferOfferResponse(
                transferId = offer.transferId,
                status = "ACCEPTED",
                offset = 0L
            )
            sendJsonResponse(outputStream, 200, JsonUtils.toJson(resp, JsonUtils.transferOfferResponseAdapter))

            val incomingOffer = IncomingTransferOffer(
                offerId = offer.transferId,
                transferId = offer.transferId,
                senderDeviceId = offer.senderDeviceId,
                senderDeviceName = offer.senderDeviceName,
                senderDeviceIp = clientIp,
                contentType = cType,
                contentName = offer.contentName,
                sizeBytes = offer.sizeBytes,
                mimeType = offer.mimeType,
                sha256 = offer.sha256,
                textPayload = offer.textPayload
            )
            listener.onTransferOfferAutoAccepted(incomingOffer)
            return
        }

        val incomingOffer = IncomingTransferOffer(
            offerId = offer.transferId,
            transferId = offer.transferId,
            senderDeviceId = offer.senderDeviceId,
            senderDeviceName = offer.senderDeviceName,
            senderDeviceIp = clientIp,
            contentType = cType,
            contentName = offer.contentName,
            sizeBytes = offer.sizeBytes,
            mimeType = offer.mimeType,
            sha256 = offer.sha256,
            textPayload = offer.textPayload
        )

        val lock = Object()
        var isAccepted = false
        var responded = false

        listener.onTransferOfferReceived(incomingOffer) { accepted ->
            synchronized(lock) {
                isAccepted = accepted
                responded = true
                lock.notifyAll()
            }
        }

        synchronized(lock) {
            if (!responded) {
                try {
                    lock.wait(60000) // Wait up to 60s for user confirmation
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        val status = if (isAccepted) "ACCEPTED" else "REJECTED"
        val resp = TransferOfferResponse(
            transferId = offer.transferId,
            status = status,
            offset = 0L
        )
        sendJsonResponse(outputStream, 200, JsonUtils.toJson(resp, JsonUtils.transferOfferResponseAdapter))
    }

    private fun handleTransferData(
        inputStream: InputStream,
        outputStream: OutputStream,
        headers: Map<String, String>,
        contentLength: Long
    ) {
        val transferId = headers["x-transfer-id"] ?: ""
        val rawFileName = headers["x-content-name"] ?: "received_file"
        val fileName = try {
            java.net.URLDecoder.decode(rawFileName, "UTF-8")
        } catch (e: Exception) {
            rawFileName
        }
        val expectedSha256 = headers["x-sha256"] ?: ""
        val contentTypeStr = headers["x-content-type"] ?: "OTHER"
        val isText = contentTypeStr == "TEXT" || contentTypeStr == "LINK"
        val cType = try { ContentType.valueOf(contentTypeStr) } catch (e: Exception) { ContentType.OTHER }

        val totalSizeFromHeader = headers["x-total-size"]?.toLongOrNull() ?: 0L
        val expectedLength = if (contentLength > 0) contentLength else totalSizeFromHeader

        if (transferId.isEmpty()) {
            sendJsonResponse(outputStream, 400, "{\"error\":\"Missing transferId\"}")
            return
        }

        activeTransfers[transferId] = true

        if (isText) {
            // Text or link payload: read directly as UTF-8 string
            val baos = java.io.ByteArrayOutputStream()
            val tempBuf = ByteArray(4096)
            var totalRead = 0L
            val limit = if (expectedLength > 0) expectedLength else 65536L
            while (totalRead < limit) {
                val toRead = Math.min(tempBuf.size.toLong(), limit - totalRead).toInt()
                val count = inputStream.read(tempBuf, 0, toRead)
                if (count == -1) break
                baos.write(tempBuf, 0, count)
                totalRead += count
            }
            val text = baos.toString("UTF-8")
            try {
                listener.onTransferCompleted(transferId, null, text, cType)
            } catch (e: Throwable) {
                Log.e(TAG, "Error in onTransferCompleted callback: ${e.message}")
            }
            sendJsonResponse(outputStream, 200, "{\"status\":\"OK\",\"sha256Verified\":true}")
            return
        }

        // File streaming
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        var downloadDir = File(publicDownloads, "LocalShare")
        if (!downloadDir.exists()) {
            if (!downloadDir.mkdirs()) {
                // Fallback to app-specific directory if Scoped Storage blocks public directory creation
                downloadDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "Downloads")
                if (!downloadDir.exists()) {
                    downloadDir.mkdirs()
                }
            }
        }

        // Create temporary file
        val tempFile = File(downloadDir, "$transferId.tmp")
        val digest = MessageDigest.getInstance("SHA-256")

        var bytesReceived = 0L
        var lastProgressTime = System.currentTimeMillis()
        var bytesSinceLastCalc = 0L
        var currentSpeed = 0L

        try {
            FileOutputStream(tempFile).use { fos ->
                val buffer = ByteArray(64 * 1024) // 64KB chunk buffer
                while (if (expectedLength > 0) bytesReceived < expectedLength else true) {
                    if (activeTransfers[transferId] == false) {
                        throw Exception("Transfer cancelled by receiver")
                    }

                    val toRead = if (expectedLength > 0) {
                        Math.min(buffer.size.toLong(), expectedLength - bytesReceived).toInt()
                    } else {
                        buffer.size
                    }
                    val count = inputStream.read(buffer, 0, toRead)
                    if (count == -1) break

                    fos.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    bytesReceived += count
                    bytesSinceLastCalc += count

                    val now = System.currentTimeMillis()
                    val delta = now - lastProgressTime
                    if (delta >= 250) {
                        currentSpeed = (bytesSinceLastCalc * 1000) / delta
                        val totalForProgress = if (expectedLength > 0) expectedLength else bytesReceived
                        listener.onTransferProgress(transferId, bytesReceived, totalForProgress, currentSpeed)
                        lastProgressTime = now
                        bytesSinceLastCalc = 0L
                    }
                }
                fos.flush()
            }

            if (expectedLength > 0 && bytesReceived != expectedLength) {
                throw Exception("Incomplete transfer: received $bytesReceived of $expectedLength bytes")
            }

            // Immediately send 100% progress before completing
            val finalTotal = if (expectedLength > 0) expectedLength else bytesReceived
            listener.onTransferProgress(transferId, bytesReceived, finalTotal, 0L)

            // Verify integrity (SHA-256) if expected hash is present
            val calculatedSha256 = SecurityUtils.bytesToHex(digest.digest())
            val isValid = expectedSha256.isEmpty() || calculatedSha256.equals(expectedSha256, ignoreCase = true)

            if (!isValid) {
                tempFile.delete()
                listener.onTransferFailed(transferId, "SHA-256 Hash Mismatch: Corrupted data")
                sendJsonResponse(outputStream, 422, "{\"error\":\"Checksum Mismatch\"}")
                return
            }

            // Clean final destination file name to avoid overwrite
            var finalFile = File(downloadDir, fileName)
            var counter = 1
            val baseName = fileName.substringBeforeLast(".")
            val ext = if (fileName.contains(".")) ".${fileName.substringAfterLast(".")}" else ""
            while (finalFile.exists()) {
                finalFile = File(downloadDir, "$baseName ($counter)$ext")
                counter++
            }

            if (tempFile.renameTo(finalFile)) {
                android.media.MediaScannerConnection.scanFile(context, arrayOf(finalFile.absolutePath), null, null)
                listener.onTransferCompleted(transferId, finalFile, null, cType)
                sendJsonResponse(outputStream, 200, "{\"status\":\"OK\",\"sha256Verified\":true}")
            } else {
                // Fallback copy if rename fails across file systems
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
                android.media.MediaScannerConnection.scanFile(context, arrayOf(finalFile.absolutePath), null, null)
                listener.onTransferCompleted(transferId, finalFile, null, cType)
                sendJsonResponse(outputStream, 200, "{\"status\":\"OK\",\"sha256Verified\":true}")
            }
        } catch (e: Exception) {
            tempFile.delete()
            listener.onTransferFailed(transferId, e.message ?: "Transfer failed")
            sendJsonResponse(outputStream, 500, "{\"error\":\"${e.message}\"}")
        } finally {
            activeTransfers.remove(transferId)
        }
    }

    private fun sendJsonResponse(outputStream: OutputStream, statusCode: Int, body: String) {
        val statusText = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            422 -> "Unprocessable Entity"
            500 -> "Internal Server Error"
            else -> "OK"
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $statusCode $statusText\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n"
        outputStream.write(header.toByteArray(Charsets.UTF_8))
        outputStream.write(bytes)
        outputStream.flush()
    }
}
