package com.example.networking

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

object NetworkUtils {
    const val DEFAULT_TRANSFER_PORT = 49880
    const val DEFAULT_HTTP_PORT = 8080
    const val DISCOVERY_UDP_PORT = 49888

    /**
     * Returns the best local IPv4 address for LAN / Hotspot / Wi-Fi Direct transfers.
     * Prioritizes Wi-Fi Direct (`p2p*`), Hotspot (`ap*`, `swlan*`, `softap*`), then Wi-Fi (`wlan*`).
     */
    fun getBestLocalIpAddress(): String? {
        val candidates = getAllLocalIpv4Addresses()
        if (candidates.isEmpty()) return null
        val scored = candidates.sortedBy { (iface, ip) ->
            val name = iface.lowercase()
            when {
                name.startsWith("p2p") -> 1
                name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 2
                name.startsWith("wlan") -> 3
                ip.startsWith("192.168.") -> 4
                ip.startsWith("10.") -> 5
                else -> 6
            }
        }
        return scored.firstOrNull()?.second
    }

    fun getAllLocalIpv4Addresses(): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        runCatching {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val addresses = Collections.list(iface.inetAddresses)
                for (addr in addresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        if (!host.startsWith("169.254.")) {
                            results += iface.name to host
                        }
                    }
                }
            }
        }
        return results
    }

    fun getSubnetBroadcastAddress(localIp: String?): String {
        if (localIp == null) return "255.255.255.255"
        val parts = localIp.split(".")
        if (parts.size != 4) return "255.255.255.255"
        return "${parts[0]}.${parts[1]}.${parts[2]}.255"
    }
}
