package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.model.ContentType
import com.example.data.model.Device
import com.example.data.model.IncomingPairRequest
import com.example.data.model.IncomingTransferOffer
import com.example.data.network.LocalHttpServer
import com.example.data.network.ServerListener
import com.example.data.repository.DeviceRepository
import com.example.data.repository.PreferencesRepository
import com.example.data.repository.TransferRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

class LocalShareApp : Application(), ServerListener {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var appDatabase: AppDatabase
        private set

    lateinit var preferencesRepository: PreferencesRepository
        private set

    lateinit var deviceRepository: DeviceRepository
        private set

    lateinit var transferRepository: TransferRepository
        private set

    private var httpServer: LocalHttpServer? = null

    override fun onCreate() {
        super.onCreate()
        instance = this

        appDatabase = AppDatabase.getDatabase(this)
        preferencesRepository = PreferencesRepository(this)
        deviceRepository = DeviceRepository(this, preferencesRepository, appDatabase)
        transferRepository = TransferRepository(this, appDatabase, preferencesRepository)

        // Initialize and start local HTTP server
        appScope.launch {
            val myId = preferencesRepository.getDeviceId()
            val myName = preferencesRepository.getDeviceName()

            httpServer = LocalHttpServer(
                context = applicationContext,
                getMyDeviceId = { runBlocking { preferencesRepository.getDeviceId() } },
                getMyDeviceName = { runBlocking { preferencesRepository.getDeviceName() } },
                getMyAvatarIndex = { runBlocking { preferencesRepository.getAvatarIndex() } },
                isDeviceTrusted = { devId ->
                    runBlocking { appDatabase.deviceDao().getDeviceById(devId)?.isTrusted ?: false }
                },
                isAutoAcceptTrusted = { runBlocking { preferencesRepository.isAutoAcceptTrusted() } },
                listener = this@LocalShareApp
            )
            httpServer?.start()

            // Start discovery
            deviceRepository.startDiscovery()
        }
    }

    override fun onDeviceDiscovered(device: Device) {
        deviceRepository.onExternalDeviceDiscovered(device)
    }

    override fun onPairRequestReceived(request: IncomingPairRequest, onResult: (Boolean) -> Unit) {
        deviceRepository.onIncomingPairRequest(request, onResult)
    }

    override fun onTransferOfferReceived(offer: IncomingTransferOffer, onResult: (Boolean) -> Unit) {
        transferRepository.onIncomingOffer(offer, onResult)
    }

    override fun onTransferOfferAutoAccepted(offer: IncomingTransferOffer) {
        transferRepository.onOfferAutoAccepted(offer)
    }

    override fun onTransferProgress(transferId: String, bytesReceived: Long, totalBytes: Long, speed: Long) {
        transferRepository.onServerTransferProgress(transferId, bytesReceived, totalBytes, speed)
    }

    override fun onTransferCompleted(transferId: String, savedFile: File?, textPayload: String?, contentType: ContentType) {
        transferRepository.onServerTransferCompleted(transferId, savedFile, textPayload, contentType)
    }

    override fun onTransferFailed(transferId: String, error: String) {
        transferRepository.onServerTransferFailed(transferId, error)
    }

    companion object {
        lateinit var instance: LocalShareApp
            private set
    }
}
