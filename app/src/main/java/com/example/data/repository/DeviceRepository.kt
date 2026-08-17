package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.data.local.DeviceEntity
import com.example.data.model.Device
import com.example.data.model.IncomingPairRequest
import com.example.data.model.PairStatus
import com.example.data.network.DiscoveryEngine
import com.example.data.network.LocalHttpClient
import com.example.data.network.NetworkUtils
import com.example.data.network.SecurityUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class DeviceRepository(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val appDatabase: AppDatabase
) {
    private val TAG = "DeviceRepository"
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val httpClient = LocalHttpClient(context)
    private val deviceDao = appDatabase.deviceDao()

    private val _discoveredDevices = MutableStateFlow<Map<String, Device>>(emptyMap())
    val discoveredDevices: StateFlow<List<Device>> = MutableStateFlow<List<Device>>(emptyMap<String, Device>().values.toList())

    private val _activeDevices = MutableStateFlow<List<Device>>(emptyList())
    val activeDiscoveredDevices: StateFlow<List<Device>> = _activeDevices.asStateFlow()

    private val _incomingPairRequest = MutableStateFlow<IncomingPairRequest?>(null)
    val incomingPairRequest: StateFlow<IncomingPairRequest?> = _incomingPairRequest.asStateFlow()

    private val _outgoingPairRequest = MutableStateFlow<com.example.data.model.OutgoingPairRequest?>(null)
    val outgoingPairRequest: StateFlow<com.example.data.model.OutgoingPairRequest?> = _outgoingPairRequest.asStateFlow()

    private val pairCallbacks = ConcurrentHashMap<String, (Boolean) -> Unit>()
    private var discoveryEngine: DiscoveryEngine? = null

    val trustedDevices = deviceDao.getTrustedDevices()

    init {
        // Load existing known/trusted devices from database on startup
        scope.launch {
            val myId = preferencesRepository.getDeviceId()
            deviceDao.getAllDevices().collect { dbDevices ->
                val current = _discoveredDevices.value.toMutableMap()
                dbDevices.forEach { dbDev ->
                    val isRecentOrTrusted = dbDev.isTrusted || (System.currentTimeMillis() - dbDev.lastSeen < 600_000)
                    if (dbDev.id != myId && isRecentOrTrusted && !current.containsKey(dbDev.id)) {
                        current[dbDev.id] = Device(
                            id = dbDev.id,
                            name = dbDev.name,
                            ip = dbDev.ip,
                            port = dbDev.port,
                            avatarIndex = dbDev.avatarIndex,
                            isTrusted = dbDev.isTrusted,
                            pairStatus = if (dbDev.isTrusted) PairStatus.TRUSTED else PairStatus.PAIRED,
                            lastSeen = dbDev.lastSeen
                        )
                    }
                }
                if (current.size != _discoveredDevices.value.size) {
                    _discoveredDevices.value = current
                    _activeDevices.value = current.values.sortedByDescending { it.lastSeen }
                }
            }
        }

        // Maintain active devices: never drop paired/trusted devices, allow 3 minutes for un-paired devices
        scope.launch {
            while (isActive) {
                delay(5000)
                val myId = preferencesRepository.getDeviceId()
                val now = System.currentTimeMillis()
                val current = _discoveredDevices.value
                val filtered = current.filter { 
                    it.key != myId && (it.value.isTrusted || it.value.pairStatus == PairStatus.PAIRED || (now - it.value.lastSeen < 180_000))
                }
                if (filtered.size != current.size) {
                    _discoveredDevices.value = filtered
                    _activeDevices.value = filtered.values.sortedByDescending { it.lastSeen }
                }
            }
        }
    }

    fun startDiscovery() {
        scope.launch {
            val myId = preferencesRepository.getDeviceId()
            val myName = preferencesRepository.getDeviceName()
            val myAvatar = preferencesRepository.getAvatarIndex()

            discoveryEngine?.stop()
            discoveryEngine = DiscoveryEngine(
                context = context,
                getMyDeviceId = { myId },
                getMyDeviceName = { myName },
                getMyAvatarIndex = { myAvatar },
                onDeviceFound = { dev ->
                    scope.launch {
                        handleDeviceFound(dev)
                    }
                }
            )
            discoveryEngine?.start()
        }
    }

    fun stopDiscovery() {
        discoveryEngine?.stop()
        discoveryEngine = null
    }

    fun onExternalDeviceDiscovered(device: Device) {
        scope.launch {
            handleDeviceFound(device)
        }
    }

    private suspend fun handleDeviceFound(device: Device) {
        val dbDevice = deviceDao.getDeviceById(device.id)
        val isTrusted = dbDevice?.isTrusted ?: false

        val updatedDevice = device.copy(
            isTrusted = isTrusted,
            pairStatus = if (isTrusted) PairStatus.TRUSTED else device.pairStatus
        )

        val current = _discoveredDevices.value.toMutableMap()
        
        // Evict ghost devices with the same IP (handles reinstallation with new ID on the same network IP)
        val ghostIds = current.values.filter { it.ip == device.ip && it.id != device.id }.map { it.id }
        ghostIds.forEach { ghostId ->
            current.remove(ghostId)
            deviceDao.deleteDevice(ghostId)
        }

        current[device.id] = updatedDevice
        _discoveredDevices.value = current
        _activeDevices.value = current.values.sortedByDescending { it.lastSeen }

        // Save/update in database
        deviceDao.insertOrUpdateDevice(
            DeviceEntity(
                id = device.id,
                name = device.name,
                ip = device.ip,
                port = device.port,
                isTrusted = isTrusted,
                lastSeen = System.currentTimeMillis(),
                avatarIndex = device.avatarIndex
            )
        )
    }

    suspend fun connectDirectIp(ip: String, port: Int = 53317): Result<Device> {
        return withContext(Dispatchers.IO) {
            try {
                val myId = preferencesRepository.getDeviceId()
                val myName = preferencesRepository.getDeviceName()
                val myAvatar = preferencesRepository.getAvatarIndex()

                val resp = httpClient.pingDevice(ip, port, myId, myName, myAvatar)
                if (resp != null && resp.status == "OK") {
                    val isTrusted = deviceDao.getDeviceById(resp.deviceId)?.isTrusted ?: false
                    val device = Device(
                        id = resp.deviceId,
                        name = resp.deviceName,
                        ip = ip,
                        port = resp.port,
                        avatarIndex = resp.avatarIndex,
                        isTrusted = isTrusted,
                        lastSeen = System.currentTimeMillis()
                    )
                    handleDeviceFound(device)
                    Result.success(device)
                } else {
                    Result.failure(Exception("Could not connect to $ip:$port"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun scanLocalSubnet(onProgress: (Int, Int) -> Unit) {
        withContext(Dispatchers.IO) {
            val myIp = NetworkUtils.getLocalIpAddress()
            val ips = NetworkUtils.getSubnetIps(myIp)
            val myId = preferencesRepository.getDeviceId()
            val myName = preferencesRepository.getDeviceName()
            val myAvatar = preferencesRepository.getAvatarIndex()

            var checked = 0
            val total = ips.size

            ips.chunked(15).forEach { chunk ->
                val jobs = chunk.map { ip ->
                    scope.launch {
                        try {
                            val resp = httpClient.pingDevice(ip, 53317, myId, myName, myAvatar)
                            if (resp != null) {
                                val isTrusted = deviceDao.getDeviceById(resp.deviceId)?.isTrusted ?: false
                                val device = Device(
                                    id = resp.deviceId,
                                    name = resp.deviceName,
                                    ip = ip,
                                    port = resp.port,
                                    avatarIndex = resp.avatarIndex,
                                    isTrusted = isTrusted,
                                    lastSeen = System.currentTimeMillis()
                                )
                                handleDeviceFound(device)
                            }
                        } catch (e: Exception) {
                            // Skip non-responsive IPs
                        }
                    }
                }
                jobs.forEach { it.join() }
                checked += chunk.size
                onProgress(checked, total)
            }
        }
    }

    suspend fun sendPairRequest(device: Device): PairStatus {
        return withContext(Dispatchers.IO) {
            val myId = preferencesRepository.getDeviceId()
            val myName = preferencesRepository.getDeviceName()
            val pin = SecurityUtils.generatePinCode()

            // Set outgoing request and status
            _outgoingPairRequest.value = com.example.data.model.OutgoingPairRequest(device, pin)
            updateDevicePairStatus(device.id, PairStatus.PENDING_OUTGOING)

            try {
                val resp = httpClient.sendPairRequest(
                    targetIp = device.ip,
                    targetPort = device.port,
                    myDeviceId = myId,
                    myDeviceName = myName,
                    pinCode = pin
                )

                _outgoingPairRequest.value = null

                if (resp != null && resp.status == "ACCEPTED") {
                    updateDevicePairStatus(device.id, PairStatus.PAIRED)
                    deviceDao.setTrusted(device.id, true)
                    PairStatus.PAIRED
                } else if (resp != null && resp.status == "REJECTED") {
                    updateDevicePairStatus(device.id, PairStatus.REJECTED)
                    PairStatus.REJECTED
                } else {
                    updateDevicePairStatus(device.id, PairStatus.UNPAIRED)
                    PairStatus.UNPAIRED
                }
            } catch (e: Exception) {
                _outgoingPairRequest.value = null
                updateDevicePairStatus(device.id, PairStatus.UNPAIRED)
                PairStatus.UNPAIRED
            }
        }
    }

    fun cancelOutgoingPair() {
        _outgoingPairRequest.value?.let { out ->
            updateDevicePairStatus(out.device.id, PairStatus.UNPAIRED)
        }
        _outgoingPairRequest.value = null
    }

    fun onIncomingPairRequest(request: IncomingPairRequest, onResult: (Boolean) -> Unit) {
        pairCallbacks[request.requestId] = onResult
        _incomingPairRequest.value = request
    }

    fun respondToPairRequest(requestId: String, accept: Boolean, trust: Boolean = false) {
        val callback = pairCallbacks.remove(requestId)
        callback?.invoke(accept)
        val currentReq = _incomingPairRequest.value
        if (currentReq?.requestId == requestId) {
            _incomingPairRequest.value = null
            if (accept && trust) {
                scope.launch {
                    deviceDao.setTrusted(currentReq.deviceId, true)
                }
            }
        }
    }

    suspend fun setDeviceTrusted(deviceId: String, trusted: Boolean) {
        deviceDao.setTrusted(deviceId, trusted)
        updateDevicePairStatus(deviceId, if (trusted) PairStatus.TRUSTED else PairStatus.PAIRED)
    }

    private fun updateDevicePairStatus(deviceId: String, status: PairStatus) {
        val current = _discoveredDevices.value.toMutableMap()
        current[deviceId]?.let {
            current[deviceId] = it.copy(pairStatus = status)
            _discoveredDevices.value = current
            _activeDevices.value = current.values.sortedByDescending { dev -> dev.lastSeen }
        }
    }
}
