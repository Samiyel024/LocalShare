package com.example.data.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.example.data.model.Device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

class DiscoveryEngine(
    private val context: Context,
    private val getMyDeviceId: () -> String,
    private val getMyDeviceName: () -> String,
    private val getMyAvatarIndex: () -> Int,
    private val onDeviceFound: (Device) -> Unit
) {
    private val TAG = "DiscoveryEngine"
    private val SERVICE_TYPE = "_localshare._tcp."
    private val UDP_PORT = 53318
    private val SERVER_PORT = 53317

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private var multicastLock: WifiManager.MulticastLock? = null
    private var udpSocket: DatagramSocket? = null
    private var isRunning = false
    private val scope = CoroutineScope(Dispatchers.IO + Job())

    fun start() {
        if (isRunning) return
        isRunning = true

        acquireMulticastLock()
        registerNsdService()
        startNsdDiscovery()
        startUdpAnnouncerAndListener()
    }

    fun stop() {
        isRunning = false
        stopNsd()
        stopUdp()
        releaseMulticastLock()
    }

    private fun acquireMulticastLock() {
        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifiManager?.createMulticastLock("LocalShareMulticastLock")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (e: Exception) {
            Log.e(TAG, "MulticastLock error: ${e.message}")
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
            multicastLock = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // --- NSD / mDNS Discovery ---
    private fun registerNsdService() {
        try {
            val serviceInfo = NsdServiceInfo().apply {
                serviceName = "LocalShare_${getMyDeviceId()}"
                serviceType = SERVICE_TYPE
                port = SERVER_PORT
                setAttribute("id", getMyDeviceId())
                setAttribute("name", getMyDeviceName())
                setAttribute("avatar", getMyAvatarIndex().toString())
            }

            registrationListener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(NsdServiceInfo: NsdServiceInfo) {
                    Log.d(TAG, "NSD service registered: ${NsdServiceInfo.serviceName}")
                }
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.e(TAG, "NSD registration failed: $errorCode")
                }
                override fun onServiceUnregistered(arg0: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }

            nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        } catch (e: Exception) {
            Log.e(TAG, "Error registering NSD: ${e.message}")
        }
    }

    private fun startNsdDiscovery() {
        try {
            discoveryListener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    Log.d(TAG, "NSD Discovery started")
                }

                override fun onServiceFound(service: NsdServiceInfo) {
                    if (service.serviceType.contains("localshare")) {
                        try {
                            nsdManager?.resolveService(service, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                                    Log.e(TAG, "NSD Resolve failed: $errorCode")
                                }

                                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                    val host = serviceInfo.host?.hostAddress ?: return
                                    val myIp = NetworkUtils.getLocalIpAddress()
                                    if (host == myIp || host == "127.0.0.1") return

                                    var devId = serviceInfo.attributes["id"]?.let { String(it, Charsets.UTF_8).replace("\u0000", "") }
                                    if (devId.isNullOrEmpty()) {
                                        val name = serviceInfo.serviceName
                                        val match = Regex("LocalShare_([0-9a-fA-F-]+)").find(name)
                                        devId = match?.groupValues?.get(1) ?: name
                                    }

                                    if (devId == getMyDeviceId()) return

                                    val devNameFromAttr = serviceInfo.attributes["name"]?.let { String(it, Charsets.UTF_8).replace("\u0000", "") }
                                    val devName = if (!devNameFromAttr.isNullOrEmpty()) devNameFromAttr else serviceInfo.serviceName
                                    val avatar = serviceInfo.attributes["avatar"]?.let { String(it, Charsets.UTF_8).replace("\u0000", "").toIntOrNull() } ?: 0

                                    val device = Device(
                                        id = devId ?: serviceInfo.serviceName,
                                        name = devName,
                                        ip = host,
                                        port = serviceInfo.port,
                                        avatarIndex = avatar,
                                        lastSeen = System.currentTimeMillis()
                                    )
                                    onDeviceFound(device)
                                }
                            })
                        } catch (e: Exception) {
                            Log.e(TAG, "Error resolving NSD service: ${e.message}")
                        }
                    }
                }

                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    nsdManager?.stopServiceDiscovery(this)
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }

            nsdManager?.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            Log.e(TAG, "Error starting NSD discovery: ${e.message}")
        }
    }

    private fun stopNsd() {
        try {
            registrationListener?.let { nsdManager?.unregisterService(it) }
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            registrationListener = null
            discoveryListener = null
        }
    }

    // --- UDP Broadcast Discovery (Fallback & Hotspot Instant Discovery) ---
    private fun startUdpAnnouncerAndListener() {
        // Listener
        scope.launch {
            try {
                udpSocket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(UDP_PORT))
                    broadcast = true
                }

                val buffer = ByteArray(2048)
                while (isRunning && udpSocket != null && !udpSocket!!.isClosed) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    udpSocket?.receive(packet)

                    val message = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val senderIp = packet.address.hostAddress ?: ""
                    val myIp = NetworkUtils.getLocalIpAddress()

                    if (senderIp.isNotEmpty() && senderIp != myIp && senderIp != "127.0.0.1") {
                        parseUdpMessage(message, senderIp)
                    }
                }
            } catch (e: Exception) {
                if (isRunning) Log.e(TAG, "UDP listener error: ${e.message}")
            }
        }

        // Active Announcer (burst on startup, then periodic every 1.8 seconds)
        scope.launch {
            var iterations = 0
            while (isRunning) {
                try {
                    sendUdpBroadcast()
                } catch (e: Exception) {
                    // Ignore transient network errors
                }

                // Fast burst for first 3 iterations (300ms delay), then every 1.8s
                if (iterations < 3) {
                    iterations++
                    delay(300)
                } else {
                    delay(1800)
                }
            }
        }
    }

    private fun sendUdpBroadcast() {
        val announceMsg = "LOCALSHARE|${getMyDeviceId()}|${getMyDeviceName()}|$SERVER_PORT|${getMyAvatarIndex()}"
        val bytes = announceMsg.toByteArray(Charsets.UTF_8)

        var sendSocket: DatagramSocket? = null
        try {
            sendSocket = DatagramSocket()
            sendSocket.broadcast = true

            // 1. Send to standard global broadcast
            try {
                val globalAddr = InetAddress.getByName("255.255.255.255")
                sendSocket.send(DatagramPacket(bytes, bytes.size, globalAddr, UDP_PORT))
            } catch (e: Exception) {}

            // 2. Broadcast on all network interface broadcast addresses
            try {
                val interfaces = java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())
                for (iface in interfaces) {
                    if (iface.isLoopback || !iface.isUp) continue
                    for (ifaceAddr in iface.interfaceAddresses) {
                        val bcast = ifaceAddr.broadcast
                        if (bcast != null) {
                            try {
                                sendSocket.send(DatagramPacket(bytes, bytes.size, bcast, UDP_PORT))
                            } catch (e: Exception) {}
                        }
                    }
                }
            } catch (e: Exception) {}

            // 3. Subnet broadcast and hotspot gateway handling
            val myIp = NetworkUtils.getLocalIpAddress()
            val parts = myIp.split(".")
            if (parts.size == 4) {
                // Subnet broadcast
                try {
                    val subnetBroadcast = "${parts[0]}.${parts[1]}.${parts[2]}.255"
                    val subnetAddr = InetAddress.getByName(subnetBroadcast)
                    sendSocket.send(DatagramPacket(bytes, bytes.size, subnetAddr, UDP_PORT))
                } catch (e: Exception) {}

                // If on Hotspot client (e.g. 192.168.43.X, X != 1), also send directly to Hotspot host gateway (192.168.43.1)
                if (myIp.startsWith("192.168.43.") && myIp != "192.168.43.1") {
                    try {
                        val gatewayAddr = InetAddress.getByName("192.168.43.1")
                        sendSocket.send(DatagramPacket(bytes, bytes.size, gatewayAddr, UDP_PORT))
                    } catch (e: Exception) {}
                }

                // If Hotspot host (192.168.43.1), probe first 15 hotspot client IPs
                if (myIp == "192.168.43.1") {
                    for (c in 2..16) {
                        try {
                            val clientAddr = InetAddress.getByName("192.168.43.$c")
                            sendSocket.send(DatagramPacket(bytes, bytes.size, clientAddr, UDP_PORT))
                        } catch (e: Exception) {}
                    }
                }
            }
        } catch (e: Exception) {
            // Ignore
        } finally {
            try {
                sendSocket?.close()
            } catch (e: Exception) {}
        }
    }

    private fun parseUdpMessage(message: String, senderIp: String) {
        if (message.startsWith("LOCALSHARE|") || message.startsWith("LOCALSHARE_REPLY|")) {
            val isInitial = message.startsWith("LOCALSHARE|")
            val parts = message.split("|")
            if (parts.size >= 5) {
                val devId = parts[1].trim().replace("\u0000", "")
                val devName = parts[2].trim().replace("\u0000", "")
                val port = parts[3].trim().replace("\u0000", "").toIntOrNull() ?: SERVER_PORT
                val avatar = parts[4].trim().replace("\u0000", "").toIntOrNull() ?: 0

                if (devId != getMyDeviceId()) {
                    val device = Device(
                        id = devId,
                        name = devName,
                        ip = senderIp,
                        port = port,
                        avatarIndex = avatar,
                        lastSeen = System.currentTimeMillis()
                    )
                    onDeviceFound(device)

                    // If this was an initial broadcast announcement, send back an immediate direct unicast reply!
                    if (isInitial) {
                        sendDirectUdpReply(senderIp)
                    }
                }
            }
        }
    }

    private fun sendDirectUdpReply(targetIp: String) {
        scope.launch {
            var replySocket: DatagramSocket? = null
            try {
                val replyMsg = "LOCALSHARE_REPLY|${getMyDeviceId()}|${getMyDeviceName()}|$SERVER_PORT|${getMyAvatarIndex()}"
                val bytes = replyMsg.toByteArray(Charsets.UTF_8)
                val targetAddr = InetAddress.getByName(targetIp)
                val packet = DatagramPacket(bytes, bytes.size, targetAddr, UDP_PORT)

                replySocket = DatagramSocket()
                replySocket.send(packet)
            } catch (e: Exception) {
                // Ignore
            } finally {
                try {
                    replySocket?.close()
                } catch (e: Exception) {}
            }
        }
    }

    private fun stopUdp() {
        try {
            udpSocket?.close()
            udpSocket = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
