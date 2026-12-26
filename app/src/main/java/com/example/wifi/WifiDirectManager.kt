package com.example.wifi

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import com.example.core.ConnectionMethod
import com.example.core.DiscoveredDevice
import com.example.core.PermissionHelper
import com.example.networking.NetworkUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiDirectState(
    val isSupported: Boolean = false,
    val isDiscovering: Boolean = false,
    val isConnected: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerAddress: String? = null,
    val peers: List<DiscoveredDevice> = emptyList(),
    val statusMessage: String? = null,
)

class WifiDirectManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiverRegistered = false

    private val _state = MutableStateFlow(WifiDirectState(isSupported = manager != null))
    val state: StateFlow<WifiDirectState> = _state.asStateFlow()

    private val peerListener = WifiP2pManager.PeerListListener { peerList ->
        val mapped = peerList.deviceList.map { device ->
            DiscoveredDevice(
                id = "p2p_${device.deviceAddress}",
                name = device.deviceName.ifBlank { "Wi-Fi Direct Device" },
                host = "",
                port = NetworkUtils.DEFAULT_TRANSFER_PORT,
                method = ConnectionMethod.WIFI_DIRECT,
            )
        }
        _state.value = _state.value.copy(peers = mapped)
    }

    private val connectionListener = WifiP2pManager.ConnectionInfoListener { info: WifiP2pInfo ->
        if (info.groupFormed) {
            _state.value = _state.value.copy(
                isConnected = true,
                isGroupOwner = info.isGroupOwner,
                groupOwnerAddress = info.groupOwnerAddress?.hostAddress,
                statusMessage = if (info.isGroupOwner) {
                    "Wi-Fi Direct group ready (Host)"
                } else {
                    "Connected to Wi-Fi Direct host ${info.groupOwnerAddress?.hostAddress.orEmpty()}"
                },
            )
        } else {
            _state.value = _state.value.copy(
                isConnected = false,
                groupOwnerAddress = null,
            )
        }
    }

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    if (PermissionHelper.hasWifiDiscoveryPermission(appContext)) {
                        manager?.requestPeers(channel, peerListener)
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    @Suppress("DEPRECATION")
                    val netInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                    } else {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                    }
                    if (netInfo?.isConnected == true) {
                        manager?.requestConnectionInfo(channel, connectionListener)
                    } else {
                        _state.value = _state.value.copy(
                            isConnected = false,
                            groupOwnerAddress = null,
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        val p2p = manager ?: run {
            _state.value = _state.value.copy(statusMessage = "Wi-Fi Direct is not supported on this device.")
            return
        }
        if (!PermissionHelper.hasWifiDiscoveryPermission(appContext)) {
            _state.value = _state.value.copy(statusMessage = "Grant Nearby Wi-Fi / Location permission for Wi-Fi Direct.")
            return
        }
        ensureInitialized(p2p)
        registerReceiverIfNeeded()
        p2p.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _state.value = _state.value.copy(isDiscovering = true, statusMessage = "Scanning Wi-Fi Direct peers...")
            }

            override fun onFailure(reason: Int) {
                val label = when (reason) {
                    WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unavailable on this hardware."
                    WifiP2pManager.BUSY -> "Wi-Fi Direct is busy. Try again in a moment."
                    else -> "Wi-Fi Direct scan failed (code $reason). Use LAN or Hotspot."
                }
                _state.value = _state.value.copy(isDiscovering = false, statusMessage = label)
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String) {
        val p2p = manager ?: return
        if (!PermissionHelper.hasWifiDiscoveryPermission(appContext)) return
        ensureInitialized(p2p)
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress.removePrefix("p2p_")
        }
        p2p.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _state.value = _state.value.copy(statusMessage = "Connecting over Wi-Fi Direct...")
            }

            override fun onFailure(reason: Int) {
                _state.value = _state.value.copy(statusMessage = "Wi-Fi Direct connection failed (code $reason).")
            }
        })
    }

    fun stopDiscoveryAndCleanup() {
        if (PermissionHelper.hasWifiDiscoveryPermission(appContext)) {
            runCatching { manager?.stopPeerDiscovery(channel, null) }
        }
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        _state.value = _state.value.copy(isDiscovering = false)
    }

    fun removeGroup() {
        runCatching { manager?.removeGroup(channel, null) }
        _state.value = _state.value.copy(isConnected = false, groupOwnerAddress = null)
    }

    private fun ensureInitialized(p2p: WifiP2pManager) {
        if (channel == null) {
            channel = p2p.initialize(appContext, Looper.getMainLooper(), null)
        }
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            appContext.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    companion object {
        fun describeStatus(device: WifiP2pDevice): String = when (device.status) {
            WifiP2pDevice.CONNECTED -> "Connected"
            WifiP2pDevice.INVITED -> "Invited"
            WifiP2pDevice.AVAILABLE -> "Available"
            else -> "Unavailable"
        }
    }
}
