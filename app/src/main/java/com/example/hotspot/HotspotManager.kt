package com.example.hotspot

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.core.PermissionHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HotspotState(
    val isActive: Boolean = false,
    val ssid: String? = null,
    val passphrase: String? = null,
    val requiresManualHotspot: Boolean = false,
    val message: String? = null,
)

/**
 * Manages offline local-only Wi-Fi hotspot on Android 8+ using supported platform APIs.
 * Never attempts to bypass system restrictions or connect to external Wi-Fi silently.
 */
class HotspotManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    private val _state = MutableStateFlow(HotspotState())
    val state: StateFlow<HotspotState> = _state.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startLocalHotspot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            _state.value = HotspotState(
                requiresManualHotspot = true,
                message = "Android 7 and older require enabling Portable Hotspot manually in system Settings.",
            )
            return
        }
        if (wifiManager == null) {
            _state.value = HotspotState(
                requiresManualHotspot = true,
                message = "No Wi-Fi hardware detected. Use Bluetooth fallback.",
            )
            return
        }
        if (!PermissionHelper.hasWifiDiscoveryPermission(appContext)) {
            _state.value = HotspotState(
                requiresManualHotspot = true,
                message = "Grant Nearby Wi-Fi permission to start a local hotspot, or enable Hotspot manually.",
            )
            return
        }

        try {
            wifiManager.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                        reservation = res
                        val (ssid, pass) = extractCredentials(res)
                        _state.value = HotspotState(
                            isActive = true,
                            ssid = ssid,
                            passphrase = pass,
                            requiresManualHotspot = false,
                            message = "Local hotspot active. Connect the other device to this Wi-Fi network.",
                        )
                    }

                    override fun onStopped() {
                        reservation = null
                        _state.value = HotspotState(
                            isActive = false,
                            message = "Local hotspot stopped.",
                        )
                    }

                    override fun onFailed(reason: Int) {
                        val reasonMsg = when (reason) {
                            ERROR_TETHERING_DISALLOWED -> "System hotspot is disabled on this device. Enable Portable Hotspot in Settings."
                            ERROR_INCOMPATIBLE_MODE -> "Turn off existing hotspot or Wi-Fi tethering first, then try again."
                            else -> "Could not start automatic hotspot (code $reason). You can enable Hotspot manually in Settings."
                        }
                        _state.value = HotspotState(
                            isActive = false,
                            requiresManualHotspot = true,
                            message = reasonMsg,
                        )
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (_: Exception) {
            _state.value = HotspotState(
                isActive = false,
                requiresManualHotspot = true,
                message = "Device restrictions prevented automatic hotspot. Open System Hotspot Settings to share offline.",
            )
        }
    }

    fun stopLocalHotspot() {
        runCatching { reservation?.close() }
        reservation = null
        _state.value = HotspotState(isActive = false)
    }

    @Suppress("DEPRECATION")
    private fun extractCredentials(res: WifiManager.LocalOnlyHotspotReservation): Pair<String?, String?> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cfg = res.softApConfiguration
            val ssid = cfg.ssid ?: cfg.wifiSsid?.toString()
            ssid to cfg.passphrase
        } else {
            val cfg = res.wifiConfiguration
            cfg?.SSID to cfg?.preSharedKey
        }
    }
}
