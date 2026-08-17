package com.example.data.network

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.model.ContentType
import com.example.data.model.Device
import com.example.data.model.HelloMessage
import com.example.data.model.HelloResponse
import com.example.data.model.PairRequestMessage
import com.example.data.model.PairResponseMessage
import com.example.data.model.TransferItem
import com.example.data.model.TransferOfferMessage
import com.example.data.model.TransferOfferResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class LocalHttpClient(private val context: Context) {
    private val TAG = "LocalHttpClient"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS)
        .writeTimeout(75, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val cancelMap = ConcurrentHashMap<String, Boolean>()

    fun cancel(transferId: String) {
        cancelMap[transferId] = true
    }

    suspend fun pingDevice(ip: String, port: Int, myDeviceId: String, myDeviceName: String, myAvatar: Int): HelloResponse? {
        return withContext(Dispatchers.IO) {
            try {
                val req = HelloMessage(
                    deviceId = myDeviceId,
                    deviceName = myDeviceName,
                    port = port,
                    avatarIndex = myAvatar
                )
                val jsonBody = JsonUtils.toJson(req, JsonUtils.helloAdapter)
                val request = Request.Builder()
                    .url("http://$ip:$port/api/hello")
                    .addHeader("Connection", "close")
                    .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: ""
                        JsonUtils.fromJson(body, JsonUtils.helloResponseAdapter)
                    } else null
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    suspend fun sendPairRequest(
        targetIp: String,
        targetPort: Int,
        myDeviceId: String,
        myDeviceName: String,
        pinCode: String
    ): PairResponseMessage? {
        return withContext(Dispatchers.IO) {
            try {
                val pairMsg = PairRequestMessage(
                    requestId = java.util.UUID.randomUUID().toString(),
                    deviceId = myDeviceId,
                    deviceName = myDeviceName,
                    pinCode = pinCode
                )
                val json = JsonUtils.toJson(pairMsg, JsonUtils.pairRequestAdapter)
                val request = Request.Builder()
                    .url("http://$targetIp:$targetPort/api/pair/request")
                    .addHeader("Connection", "close")
                    .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: ""
                        JsonUtils.fromJson(body, JsonUtils.pairResponseAdapter)
                    } else null
                }
            } catch (e: Exception) {
                Log.e(TAG, "Pair request failed: ${e.message}")
                null
            }
        }
    }

    suspend fun sendTransferOffer(
        targetIp: String,
        targetPort: Int,
        offer: TransferOfferMessage
    ): TransferOfferResponse? {
        return withContext(Dispatchers.IO) {
            try {
                val json = JsonUtils.toJson(offer, JsonUtils.transferOfferAdapter)
                val request = Request.Builder()
                    .url("http://$targetIp:$targetPort/api/transfer/offer")
                    .addHeader("Connection", "close")
                    .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: ""
                        JsonUtils.fromJson(body, JsonUtils.transferOfferResponseAdapter)
                    } else null
                }
            } catch (e: Exception) {
                Log.e(TAG, "Transfer offer failed: ${e.message}")
                null
            }
        }
    }

    suspend fun streamData(
        targetIp: String,
        targetPort: Int,
        item: TransferItem,
        onProgress: (bytesSent: Long, totalBytes: Long, speed: Long) -> Unit
    ): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            cancelMap[item.transferId] = false
            try {
                val isTextOrLink = item.contentType == ContentType.TEXT || item.contentType == ContentType.LINK

                val requestBody = object : RequestBody() {
                    override fun contentType() = "application/octet-stream".toMediaType()

                    override fun contentLength(): Long {
                        return if (isTextOrLink) {
                            (item.textPayload?.toByteArray(Charsets.UTF_8)?.size?.toLong()) ?: 0L
                        } else {
                            if (item.sizeBytes <= 0L) -1L else item.sizeBytes
                        }
                    }

                    override fun writeTo(sink: BufferedSink) {
                        if (isTextOrLink) {
                            val bytes = item.textPayload?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                            sink.write(bytes)
                            onProgress(bytes.size.toLong(), bytes.size.toLong(), 0L)
                            return
                        }

                        // Open InputStream from Uri or File path
                        val inputStream: InputStream? = try {
                            val uri = if (item.contentUriOrPath.isNotEmpty()) Uri.parse(item.contentUriOrPath) else null
                            if (uri != null && (uri.scheme == "content" || uri.scheme == "file" || uri.scheme == "android.resource")) {
                                context.contentResolver.openInputStream(uri)
                            } else if (item.contentUriOrPath.isNotEmpty()) {
                                java.io.File(item.contentUriOrPath).inputStream()
                            } else null
                        } catch (e: Exception) {
                            try {
                                val uri = Uri.parse(item.contentUriOrPath)
                                if (uri.path != null) java.io.File(uri.path!!).inputStream() else null
                            } catch (e2: Exception) {
                                null
                            }
                        }

                        if (inputStream == null) {
                            throw Exception("Cannot open file stream for: ${item.contentName}")
                        }

                        val buffer = ByteArray(64 * 1024) // 64KB buffer
                        var bytesSent = 0L
                        var lastProgressTime = System.currentTimeMillis()
                        var bytesSinceLastCalc = 0L
                        var currentSpeed = 0L

                        inputStream.use { input ->
                            var count: Int
                            while (input.read(buffer).also { count = it } != -1) {
                                if (cancelMap[item.transferId] == true) {
                                    throw Exception("Transfer cancelled by user")
                                }

                                sink.write(buffer, 0, count)
                                bytesSent += count
                                bytesSinceLastCalc += count

                                val now = System.currentTimeMillis()
                                val delta = now - lastProgressTime
                                if (delta >= 250) {
                                    currentSpeed = (bytesSinceLastCalc * 1000) / delta
                                    onProgress(bytesSent, item.sizeBytes, currentSpeed)
                                    lastProgressTime = now
                                    bytesSinceLastCalc = 0L
                                }
                            }
                            sink.flush()
                        }
                        onProgress(bytesSent, item.sizeBytes, 0L)
                    }
                }

                val request = Request.Builder()
                    .url("http://$targetIp:$targetPort/api/transfer/data")
                    .addHeader("X-Transfer-Id", item.transferId)
                    .addHeader("X-Content-Name", java.net.URLEncoder.encode(item.contentName, "UTF-8"))
                    .addHeader("X-Total-Size", item.sizeBytes.toString())
                    .addHeader("X-Sha256", item.sha256)
                    .addHeader("X-Content-Type", item.contentType.name)
                    .addHeader("Connection", "close")
                    .post(requestBody)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        Result.success(true)
                    } else {
                        Result.failure(Exception("Receiver rejected data stream: ${response.code}"))
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Stream data error: ${e.message}")
                Result.failure(e)
            } finally {
                cancelMap.remove(item.transferId)
            }
        }
    }
}
