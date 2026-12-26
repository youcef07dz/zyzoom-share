package com.example.networking

import com.example.core.ConnectionMethod
import com.example.core.DiscoveredDevice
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

/**
 * Lightweight UDP beacon discovery for devices on the same local Wi-Fi or Hotspot subnet.
 * Requires zero cloud services, zero internet access, and shuts down immediately when cancelled.
 */
class DiscoveryBeacon {
    private var broadcastJob: Job? = null
    private var listenJob: Job? = null

    fun startBroadcasting(
        scope: CoroutineScope,
        deviceId: String,
        deviceName: String,
        transferPort: Int,
        method: ConnectionMethod,
    ) {
        stopBroadcasting()
        broadcastJob = scope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                while (isActive) {
                    val localIp = NetworkUtils.getBestLocalIpAddress() ?: "0.0.0.0"
                    val safeName = deviceName.replace("|", " ").take(32)
                    val msg = "ZYZ_BEACON|$deviceId|$safeName|$localIp|$transferPort|${method.name}"
                    val bytes = msg.toByteArray(Charsets.UTF_8)

                    val targets = linkedSetOf(
                        "255.255.255.255",
                        NetworkUtils.getSubnetBroadcastAddress(localIp),
                    )
                    for (target in targets) {
                        runCatching {
                            val packet = DatagramPacket(
                                bytes,
                                bytes.size,
                                InetAddress.getByName(target),
                                NetworkUtils.DISCOVERY_UDP_PORT,
                            )
                            socket.send(packet)
                        }
                    }
                    delay(1800L)
                }
            } catch (_: Exception) {
                // Socket closed or network unavailable; stop silently without draining battery.
            } finally {
                socket?.close()
            }
        }
    }

    fun startListening(
        scope: CoroutineScope,
        selfDeviceId: String,
        onDeviceDiscovered: (DiscoveredDevice) -> Unit,
    ) {
        stopListening()
        listenJob = scope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = 2000
                    bind(InetSocketAddress(NetworkUtils.DISCOVERY_UDP_PORT))
                }
                val buffer = ByteArray(1024)
                while (isActive) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val message = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        parseBeacon(message, packet.address?.hostAddress, selfDeviceId)?.let { device ->
                            onDeviceDiscovered(device)
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Normal periodic timeout so coroutine checks cancellation promptly.
                    }
                }
            } catch (_: Exception) {
                // Port unavailable or offline; QR & manual pairing remain available.
            } finally {
                socket?.close()
            }
        }
    }

    fun stopBroadcasting() {
        broadcastJob?.cancel()
        broadcastJob = null
    }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
    }

    fun stopAll() {
        stopBroadcasting()
        stopListening()
    }

    private fun parseBeacon(raw: String, sourceIp: String?, selfId: String): DiscoveredDevice? {
        val parts = raw.trim().split("|")
        if (parts.size < 6 || parts[0] != "ZYZ_BEACON") return null
        val id = parts[1]
        if (id == selfId) return null
        val name = parts[2].ifBlank { "Android Device" }
        val reportedIp = parts[3].takeIf { it != "0.0.0.0" && it.isNotBlank() } ?: sourceIp ?: return null
        val port = parts[4].toIntOrNull() ?: NetworkUtils.DEFAULT_TRANSFER_PORT
        val method = runCatching { ConnectionMethod.valueOf(parts[5]) }
            .getOrDefault(ConnectionMethod.LOCAL_WIFI)
        return DiscoveredDevice(
            id = id,
            name = name,
            host = reportedIp,
            port = port,
            method = method,
            lastSeenMs = System.currentTimeMillis(),
        )
    }
}
