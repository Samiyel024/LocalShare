package com.example.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.io.InputStream
import java.io.File
import java.io.FileInputStream
import java.util.Collections
import kotlin.random.Random

object NetworkUtils {

    fun getLocalIpAddress(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            // Prioritize wlan0, ap0, wlan1, rndis
            val sortedInterfaces = interfaces.sortedByDescending { iface ->
                when {
                    iface.name.startsWith("wlan") -> 3
                    iface.name.startsWith("ap") -> 2
                    iface.name.startsWith("rndis") -> 1
                    else -> 0
                }
            }

            for (iface in sortedInterfaces) {
                if (iface.isLoopback || !iface.isUp) continue
                val addresses = Collections.list(iface.inetAddresses)
                for (addr in addresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val hostAddress = addr.hostAddress
                        if (hostAddress != null && !hostAddress.startsWith("127.")) {
                            return hostAddress
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return "127.0.0.1"
    }

    fun getNetworkDetails(context: Context): com.example.data.model.NetworkInfo {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val localIp = getLocalIpAddress()
        val isLocalActive = localIp != "127.0.0.1"

        var isWifi = false
        var isHotspot = false
        var netName = "Offline"

        try {
            val activeNetwork = connectivityManager?.activeNetwork
            val capabilities = connectivityManager?.getNetworkCapabilities(activeNetwork)

            if (capabilities != null) {
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    isWifi = true
                    val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val info = wifiManager?.connectionInfo
                    val ssid = info?.ssid?.replace("\"", "") ?: ""
                    netName = if (ssid.isNotEmpty() && ssid != "<unknown ssid>") "Wi-Fi: $ssid" else "Connected via Wi-Fi"
                } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    netName = "Cellular Network"
                } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    netName = "Ethernet Network"
                }
            }

            // Check if local IP is typical hotspot IP (192.168.43.1 or ap0 interface up)
            if (localIp == "192.168.43.1" || localIp.startsWith("192.168.43.")) {
                isHotspot = true
                if (netName == "Offline" || !isWifi) {
                    netName = if (localIp == "192.168.43.1") "Hotspot Host (Active)" else "Hotspot Client"
                }
            } else if (isLocalActive && netName == "Offline") {
                netName = "Local Network ($localIp)"
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return com.example.data.model.NetworkInfo(
            isConnected = isLocalActive,
            isWifi = isWifi,
            isHotspot = isHotspot,
            localIp = localIp,
            networkName = netName
        )
    }

    fun getSubnetIps(baseIp: String): List<String> {
        val list = mutableListOf<String>()
        try {
            val parts = baseIp.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}."
                val myLastByte = parts[3].toIntOrNull() ?: 1
                // Add first 40 IPs and most common hotspot IPs (1, 2..20, 50..80)
                for (i in 1..254) {
                    if (i != myLastByte) {
                        list.add("$prefix$i")
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024f * 1024f))
            bytesPerSec >= 1024 -> String.format(java.util.Locale.US, "%.1f KB/s", bytesPerSec / 1024f)
            bytesPerSec > 0 -> "$bytesPerSec B/s"
            else -> ""
        }
    }

    fun formatFileSize(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
            bytes > 0 -> "$bytes B"
            else -> "0 B"
        }
    }
}

object SecurityUtils {

    fun generatePinCode(): String {
        return String.format(java.util.Locale.US, "%04d", Random.nextInt(1000, 9999))
    }

    fun calculateSha256(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            digest.update(buffer, 0, bytesRead)
        }
        return bytesToHex(digest.digest())
    }

    fun calculateFileSha256(file: File): String {
        return try {
            FileInputStream(file).use { calculateSha256(it) }
        } catch (e: Exception) {
            ""
        }
    }

    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }
}
