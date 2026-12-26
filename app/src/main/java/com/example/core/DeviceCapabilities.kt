package com.example.core

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.example.networking.NetworkUtils

object DeviceCapabilitiesDetector {

    fun detect(context: Context): DeviceCapabilities {
        val pm = context.packageManager
        val hasWifi = pm.hasSystemFeature(PackageManager.FEATURE_WIFI)
        val hasWifiDirect = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)
        val hasBluetooth = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        val hasCamera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val isWifiEnabled = try {
            wifiManager?.isWifiEnabled == true
        } catch (_: SecurityException) {
            false
        }

        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val isConnectedToWifi = try {
            val activeNetwork = connectivityManager?.activeNetwork
            val caps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } catch (_: Exception) {
            false
        }

        val localIp = NetworkUtils.getBestLocalIpAddress()

        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val isBtEnabled = try {
            bluetoothManager?.adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }

        val supportsHotspot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasWifi

        val recommended = when {
            isConnectedToWifi && localIp != null -> ConnectionMethod.LOCAL_WIFI
            hasWifiDirect && isWifiEnabled -> ConnectionMethod.WIFI_DIRECT
            supportsHotspot -> ConnectionMethod.HOTSPOT
            hasBluetooth && isBtEnabled -> ConnectionMethod.BLUETOOTH
            localIp != null -> ConnectionMethod.LOCAL_WIFI
            else -> ConnectionMethod.NONE
        }

        return DeviceCapabilities(
            hasWifiHardware = hasWifi,
            isWifiEnabled = isWifiEnabled,
            isConnectedToWifi = isConnectedToWifi,
            localIpAddress = localIp,
            supportsWifiDirect = hasWifiDirect,
            supportsLocalOnlyHotspot = supportsHotspot,
            hasBluetoothHardware = hasBluetooth,
            isBluetoothEnabled = isBtEnabled,
            hasCamera = hasCamera,
            androidSdkInt = Build.VERSION.SDK_INT,
            recommendedMethod = recommended,
        )
    }

    fun getDefaultDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model".trim()
            .ifBlank { "Android Device" }
    }
}
