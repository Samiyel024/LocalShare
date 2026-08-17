package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LocalShareApp
import com.example.data.model.Device
import com.example.data.model.IncomingPairRequest
import com.example.data.model.IncomingTransferOffer
import com.example.data.model.NetworkInfo
import com.example.data.model.PairStatus
import com.example.data.model.TransferItem
import com.example.data.network.NetworkUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LocalShareApp
    private val preferencesRepository = app.preferencesRepository
    private val deviceRepository = app.deviceRepository
    private val transferRepository = app.transferRepository

    private val _networkInfo = MutableStateFlow(NetworkUtils.getNetworkDetails(application))
    val networkInfo: StateFlow<NetworkInfo> = _networkInfo.asStateFlow()

    val myDeviceId: StateFlow<String> = preferencesRepository.deviceIdFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val myDeviceName: StateFlow<String> = preferencesRepository.deviceNameFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "Android Phone")

    val myAvatarIndex: StateFlow<Int> = preferencesRepository.avatarIndexFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val autoAcceptTrusted: StateFlow<Boolean> = preferencesRepository.autoAcceptTrustedFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val appLanguage: StateFlow<String> = preferencesRepository.appLanguageFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "en")

    val activeDiscoveredDevices: StateFlow<List<Device>> = deviceRepository.activeDiscoveredDevices
    val incomingPairRequest: StateFlow<IncomingPairRequest?> = deviceRepository.incomingPairRequest
    val outgoingPairRequest: StateFlow<com.example.data.model.OutgoingPairRequest?> = deviceRepository.outgoingPairRequest
    val incomingTransferOffer: StateFlow<IncomingTransferOffer?> = transferRepository.incomingTransferOffer

    val liveTransfers: StateFlow<List<TransferItem>> = transferRepository.liveTransfers
    val transfersHistory: StateFlow<List<TransferItem>> = transferRepository.allTransfersHistory
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val trustedDevices = deviceRepository.trustedDevices
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _selectedDevice = MutableStateFlow<Device?>(null)
    val selectedDevice: StateFlow<Device?> = _selectedDevice.asStateFlow()

    private val _isSubnetScanning = MutableStateFlow(false)
    val isSubnetScanning: StateFlow<Boolean> = _isSubnetScanning.asStateFlow()

    private val _subnetScanProgress = MutableStateFlow(Pair(0, 254))
    val subnetScanProgress: StateFlow<Pair<Int, Int>> = _subnetScanProgress.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage.asStateFlow()

    sealed class PendingShare {
        data class Text(val text: String, val isLink: Boolean) : PendingShare()
        data class SingleFile(val uri: Uri) : PendingShare()
        data class MultipleFiles(val uris: List<Uri>) : PendingShare()
    }
    private val _pendingShares = MutableStateFlow<List<PendingShare>>(emptyList())
    val pendingShares: StateFlow<List<PendingShare>> = _pendingShares.asStateFlow()

    init {
        // Monitor network changes every 4 seconds
        viewModelScope.launch {
            while (isActive) {
                _networkInfo.value = NetworkUtils.getNetworkDetails(getApplication())
                delay(4000)
            }
        }

        // Auto-select receiver device when available
        viewModelScope.launch {
            activeDiscoveredDevices.collect { deviceList ->
                if (_selectedDevice.value == null && deviceList.isNotEmpty()) {
                    _selectedDevice.value = deviceList.first()
                    processPendingShares()
                } else if (_selectedDevice.value != null) {
                    val matching = deviceList.find { it.id == _selectedDevice.value?.id }
                    if (matching != null) {
                        _selectedDevice.value = matching
                        processPendingShares()
                    }
                }
            }
        }
    }

    private fun processPendingShares() {
        val target = _selectedDevice.value ?: return
        val sharesToProcess = _pendingShares.value.toList()
        if (sharesToProcess.isEmpty()) return
        
        _pendingShares.value = emptyList()
        
        for (share in sharesToProcess) {
            when (share) {
                is PendingShare.Text -> sendText(share.text, share.isLink)
                is PendingShare.SingleFile -> sendFile(share.uri)
                is PendingShare.MultipleFiles -> sendMultipleFiles(share.uris)
            }
        }
    }

    fun selectDevice(device: Device?) {
        _selectedDevice.value = device
        if (device != null) {
            processPendingShares()
        }
    }

    fun clearUserMessage() {
        _userMessage.value = null
    }

    fun rescanDevices() {
        viewModelScope.launch {
            deviceRepository.startDiscovery()
        }
    }

    fun sendPairRequest(device: Device) {
        viewModelScope.launch {
            val res = deviceRepository.sendPairRequest(device)
            when (res) {
                PairStatus.PAIRED -> {
                    _selectedDevice.value = device.copy(pairStatus = PairStatus.PAIRED, isTrusted = true)
                    _userMessage.value = "Paired with ${device.name} successfully!"
                }
                PairStatus.REJECTED -> {
                    _userMessage.value = "${device.name} declined the pairing request"
                }
                else -> {
                    _userMessage.value = "Pairing with ${device.name} timed out. Please make sure both phones are on the same Wi-Fi / Hotspot and LocalShare is open."
                }
            }
        }
    }

    fun cancelOutgoingPair() {
        deviceRepository.cancelOutgoingPair()
    }

    fun respondToPairRequest(requestId: String, accept: Boolean, trust: Boolean = false) {
        deviceRepository.respondToPairRequest(requestId, accept, trust)
    }

    fun respondToTransferOffer(offerId: String, accept: Boolean) {
        transferRepository.respondToOffer(offerId, accept)
    }

    fun sendText(text: String, isLink: Boolean = false) {
        val target = _selectedDevice.value ?: activeDiscoveredDevices.value.firstOrNull()
        if (target == null) {
            _userMessage.value = "Waiting for a device to be selected to send text..."
            _pendingShares.value = _pendingShares.value + PendingShare.Text(text, isLink)
            return
        }
        _selectedDevice.value = target
        if (text.isBlank()) return

        viewModelScope.launch {
            val result = transferRepository.sendText(target, text.trim(), isLink)
            if (result.isFailure) {
                _userMessage.value = result.exceptionOrNull()?.message ?: "Failed to send"
            }
        }
    }

    fun sendFile(uri: Uri) {
        val target = _selectedDevice.value ?: activeDiscoveredDevices.value.firstOrNull()
        if (target == null) {
            _userMessage.value = "Waiting for a device to be selected to send file..."
            _pendingShares.value = _pendingShares.value + PendingShare.SingleFile(uri)
            return
        }
        _selectedDevice.value = target

        viewModelScope.launch {
            val result = transferRepository.sendFile(target, uri)
            if (result.isFailure) {
                _userMessage.value = result.exceptionOrNull()?.message ?: "Failed to send file"
            }
        }
    }

    fun sendMultipleFiles(uris: List<Uri>) {
        val target = _selectedDevice.value ?: activeDiscoveredDevices.value.firstOrNull()
        if (target == null) {
            _userMessage.value = "Waiting for a device to be selected to send ${uris.size} files..."
            _pendingShares.value = _pendingShares.value + PendingShare.MultipleFiles(uris)
            return
        }
        _selectedDevice.value = target

        viewModelScope.launch {
            val count = transferRepository.sendMultipleFiles(target, uris)
            _userMessage.value = "Sent $count of ${uris.size} files"
        }
    }

    fun cancelTransfer(transferId: String) {
        transferRepository.cancelTransfer(transferId)
    }

    fun openReceivedFile(item: TransferItem) {
        transferRepository.openReceivedFile(item)
    }

    fun copyToClipboard(text: String, label: String = "Text") {
        transferRepository.copyToClipboard(text, label)
    }

    fun shareItem(item: TransferItem) {
        transferRepository.shareReceivedItem(item)
    }

    fun connectDirectIp(ip: String) {
        viewModelScope.launch {
            val res = deviceRepository.connectDirectIp(ip.trim())
            if (res.isSuccess) {
                val dev = res.getOrNull()
                _selectedDevice.value = dev
                _userMessage.value = "Connected to ${dev?.name ?: ip}!"
            } else {
                _userMessage.value = "Could not find LocalShare on $ip. Check port 53317 or Wi-Fi connection."
            }
        }
    }

    fun scanSubnet() {
        if (_isSubnetScanning.value) return
        _isSubnetScanning.value = true
        viewModelScope.launch {
            deviceRepository.scanLocalSubnet { checked, total ->
                _subnetScanProgress.value = Pair(checked, total)
            }
            _isSubnetScanning.value = false
        }
    }

    fun updateDeviceName(name: String) {
        viewModelScope.launch {
            preferencesRepository.setDeviceName(name)
            deviceRepository.startDiscovery() // restart with new name
        }
    }

    fun updateAvatar(index: Int) {
        viewModelScope.launch {
            preferencesRepository.setAvatarIndex(index)
            deviceRepository.startDiscovery()
        }
    }

    fun setAutoAccept(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoAcceptTrusted(enabled)
        }
    }

    fun setTrustedDevice(deviceId: String, trusted: Boolean) {
        viewModelScope.launch {
            deviceRepository.setDeviceTrusted(deviceId, trusted)
        }
    }

    fun setLanguage(lang: String) {
        viewModelScope.launch {
            preferencesRepository.setAppLanguage(lang)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            transferRepository.clearHistory()
        }
    }

    fun deleteHistoryItem(id: String) {
        viewModelScope.launch {
            transferRepository.deleteHistoryItem(id)
        }
    }
}
