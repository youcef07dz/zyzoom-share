package com.example.networking

import android.content.Context
import com.example.core.ConnectionMethod
import com.example.core.DeviceCapabilities
import com.example.core.DeviceCapabilitiesDetector

/**
 * Intelligent Connection Engine independent of UI.
 * Evaluates available hardware, OS APIs, and active networks to select the optimal offline transport:
 * 1. Wi-Fi Direct
 * 2. Local Wi-Fi (when both devices share a network)
 * 3. Wi-Fi Hotspot (local-only or manual portable hotspot)
 * 4. Bluetooth fallback
 */
class ConnectionEngine(private val context: Context) {

    fun inspectCapabilities(): DeviceCapabilities = DeviceCapabilitiesDetector.detect(context)

    fun chooseBestMethod(
        capabilities: DeviceCapabilities,
        preferDirect: Boolean = true,
    ): ConnectionMethod {
        val ordered = listOfNotNull(
            ConnectionMethod.WIFI_DIRECT.takeIf {
                preferDirect && capabilities.supportsWifiDirect && capabilities.isWifiEnabled
            },
            ConnectionMethod.LOCAL_WIFI.takeIf {
                capabilities.isConnectedToWifi && capabilities.localIpAddress != null
            },
            ConnectionMethod.HOTSPOT.takeIf {
                capabilities.supportsLocalOnlyHotspot && capabilities.hasWifiHardware
            },
            ConnectionMethod.BLUETOOTH.takeIf {
                capabilities.hasBluetoothHardware && capabilities.isBluetoothEnabled
            },
        )
        return ordered.firstOrNull() ?: ConnectionMethod.NONE
    }

    fun explainMethod(method: ConnectionMethod): String = when (method) {
        ConnectionMethod.WIFI_DIRECT -> "Direct peer-to-peer Wi-Fi link without a router."
        ConnectionMethod.LOCAL_WIFI -> "High-speed local Wi-Fi transfer without leaving your network."
        ConnectionMethod.HOTSPOT -> "Portable hotspot transfer when no Wi-Fi router is nearby."
        ConnectionMethod.BLUETOOTH -> "Bluetooth fallback enabled. Speeds will be slower than Wi-Fi."
        ConnectionMethod.NONE -> "Enable Wi-Fi, Hotspot, or Bluetooth to transfer offline."
    }
}
