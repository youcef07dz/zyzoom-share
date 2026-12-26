package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.apkmanager.ApkManager
import com.example.apkmanager.PackageInstallResultReceiver
import com.example.bluetooth.BluetoothTransferManager
import com.example.core.AppPackageBundle
import com.example.core.AppScreen
import com.example.core.ConnectionMethod
import com.example.core.DeviceCapabilities
import com.example.core.DeviceCapabilitiesDetector
import com.example.core.DiscoveredDevice
import com.example.core.FileCategory
import com.example.core.IncomingTransferRequest
import com.example.core.PairingPayload
import com.example.core.ReceivedAppBundle
import com.example.core.ReceivedFileRecord
import com.example.core.SortOrder
import com.example.core.TransferItem
import com.example.core.TransferSessionState
import com.example.filemanager.FileBrowserManager
import com.example.hotspot.HotspotManager
import com.example.hotspot.HotspotState
import com.example.httpserver.EmbeddedHttpServer
import com.example.httpserver.HttpHostStatus
import com.example.networking.ConnectionEngine
import com.example.networking.DiscoveryBeacon
import com.example.networking.NetworkUtils
import com.example.obbmanager.ObbManager
import com.example.pairing.PairingManager
import com.example.transfer.TransferEngine
import com.example.wifi.WifiDirectManager
import com.example.wifi.WifiDirectState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PairedTarget(
    val host: String,
    val port: Int,
    val sessionId: String,
    val authSecret: String,
    val isPairingCodeAuth: Boolean,
    val deviceName: String,
    val method: ConnectionMethod,
    val bluetoothAddress: String? = null,
)

class ZyzoomViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val selfDeviceId = UUID.randomUUID().toString().take(8)

    val connectionEngine = ConnectionEngine(appContext)
    val fileBrowserManager = FileBrowserManager(appContext)
    val obbManager = ObbManager(appContext)
    val apkManager = ApkManager(appContext, obbManager)
    val wifiDirectManager = WifiDirectManager(appContext)
    val hotspotManager = HotspotManager(appContext)
    val bluetoothManager = BluetoothTransferManager(appContext)
    private val discoveryBeacon = DiscoveryBeacon()
    val transferEngine = TransferEngine(appContext, fileBrowserManager.getReceivedRootDir())
    val httpServer = EmbeddedHttpServer(appContext, fileBrowserManager.getReceivedRootDir())

    private val _currentScreen = MutableStateFlow(AppScreen.HOME)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _deviceName = MutableStateFlow(DeviceCapabilitiesDetector.getDefaultDeviceName())
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    private val _capabilities = MutableStateFlow(connectionEngine.inspectCapabilities())
    val capabilities: StateFlow<DeviceCapabilities> = _capabilities.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = _discoveredDevices.asStateFlow()

    private val _selectedTarget = MutableStateFlow<PairedTarget?>(null)
    val selectedTarget: StateFlow<PairedTarget?> = _selectedTarget.asStateFlow()

    private val _selectedItems = MutableStateFlow<List<TransferItem>>(emptyList())
    val selectedItems: StateFlow<List<TransferItem>> = _selectedItems.asStateFlow()

    private val _installedApps = MutableStateFlow<List<AppPackageBundle>>(emptyList())
    val installedApps: StateFlow<List<AppPackageBundle>> = _installedApps.asStateFlow()

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _activeCategory = MutableStateFlow(FileCategory.PHOTOS)
    val activeCategory: StateFlow<FileCategory> = _activeCategory.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.NAME)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _receiveQrPayload = MutableStateFlow("")
    val receiveQrPayload: StateFlow<String> = _receiveQrPayload.asStateFlow()

    private val _receivePairingCode = MutableStateFlow("")
    val receivePairingCode: StateFlow<String> = _receivePairingCode.asStateFlow()

    private val _receivedFiles = MutableStateFlow<List<ReceivedFileRecord>>(emptyList())
    val receivedFiles: StateFlow<List<ReceivedFileRecord>> = _receivedFiles.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private val _pendingObbRestoreBundle = MutableStateFlow<ReceivedAppBundle?>(null)
    val pendingObbRestoreBundle: StateFlow<ReceivedAppBundle?> = _pendingObbRestoreBundle.asStateFlow()

    val transferState: StateFlow<TransferSessionState> = transferEngine.sessionState
    val incomingRequest: StateFlow<IncomingTransferRequest?> = transferEngine.incomingRequest
    val wifiDirectState: StateFlow<WifiDirectState> = wifiDirectManager.state
    val hotspotState: StateFlow<HotspotState> = hotspotManager.state
    val httpHostStatus: StateFlow<HttpHostStatus> = httpServer.status
    val installEvent = PackageInstallResultReceiver.events

    init {
        refreshReceivedFiles()
        viewModelScope.launch {
            wifiDirectManager.state.collect { p2p ->
                if (p2p.peers.isNotEmpty()) {
                    _discoveredDevices.update { current -> mergeDevices(current, p2p.peers) }
                }
            }
        }
    }

    fun refreshCapabilities() {
        _capabilities.value = connectionEngine.inspectCapabilities()
    }

    fun clearStatusMessage() {
        _statusToast.value = null
    }

    fun postMessage(message: String) {
        _statusToast.value = message
    }

    fun navigateHome() {
        when (_currentScreen.value) {
            AppScreen.SEND -> stopDiscovery()
            AppScreen.RECEIVE -> stopReceiveMode()
            AppScreen.HTTP_HOST -> stopHttpHost()
            AppScreen.TRANSFER -> {}
            AppScreen.HOME -> {}
        }
        refreshCapabilities()
        _currentScreen.value = AppScreen.HOME
    }

    fun openSend() {
        refreshCapabilities()
        _currentScreen.value = AppScreen.SEND
        startDiscovery()
        if (_installedApps.value.isEmpty()) loadInstalledApps()
    }

    fun openReceive() {
        refreshCapabilities()
        refreshReceivedFiles()
        _currentScreen.value = AppScreen.RECEIVE
        startReceiveMode()
    }

    fun openHttpHost() {
        refreshCapabilities()
        refreshReceivedFiles()
        _currentScreen.value = AppScreen.HTTP_HOST
        if (!httpServer.status.value.isRunning) {
            startHttpHost()
        }
    }

    fun startDiscovery() {
        val btPaired = bluetoothManager.getPairedDevices()
        _discoveredDevices.value = btPaired
        discoveryBeacon.startListening(viewModelScope, selfDeviceId) { device ->
            _discoveredDevices.update { current -> mergeDevices(current, listOf(device)) }
        }
        wifiDirectManager.startDiscovery()
    }

    fun stopDiscovery() {
        discoveryBeacon.stopListening()
        wifiDirectManager.stopDiscoveryAndCleanup()
    }

    fun connectViaWifiDirectPeer(device: DiscoveredDevice) {
        wifiDirectManager.connectToPeer(device.id)
        postMessage("Connecting to ${device.name} via Wi-Fi Direct…")
    }

    fun selectBluetoothTarget(device: DiscoveredDevice) {
        val addr = device.bluetoothAddress ?: return
        _selectedTarget.value = PairedTarget(
            host = "",
            port = 0,
            sessionId = "bt",
            authSecret = "",
            isPairingCodeAuth = false,
            deviceName = device.name,
            method = ConnectionMethod.BLUETOOTH,
            bluetoothAddress = addr,
        )
        postMessage("Bluetooth selected. Transfers will be slower than Wi-Fi.")
    }

    fun applyQrPairing(rawQr: String): Boolean {
        val payload = PairingManager.decodePayload(rawQr) ?: run {
            postMessage("Invalid Zyzoom Share QR code.")
            return false
        }
        _selectedTarget.value = PairedTarget(
            host = payload.host,
            port = payload.port,
            sessionId = payload.sessionId,
            authSecret = payload.token,
            isPairingCodeAuth = false,
            deviceName = payload.deviceName.ifBlank { payload.host },
            method = payload.method,
        )
        postMessage("Paired with ${payload.deviceName.ifBlank { payload.host }} (${payload.method.shortLabel}).")
        return true
    }

    fun applyManualPairing(ip: String, portText: String, code: String): String? {
        val result = PairingManager.validateManualInput(ip, portText, code)
        return result.fold(
            onSuccess = { (validIp, port, validCode) ->
                _selectedTarget.value = PairedTarget(
                    host = validIp,
                    port = port,
                    sessionId = "manual",
                    authSecret = validCode,
                    isPairingCodeAuth = true,
                    deviceName = validIp,
                    method = ConnectionMethod.LOCAL_WIFI,
                )
                postMessage("Target set to $validIp:$port. Select files to send.")
                null
            },
            onFailure = { it.message ?: "Invalid pairing details." },
        )
    }

    fun clearSelectedTarget() {
        _selectedTarget.value = null
    }

    fun startReceiveMode() {
        val caps = connectionEngine.inspectCapabilities()
        val method = connectionEngine.chooseBestMethod(caps, preferDirect = false)
            .takeIf { it != ConnectionMethod.NONE } ?: ConnectionMethod.LOCAL_WIFI
        val auth = transferEngine.startReceivingServer(
            scope = viewModelScope,
            port = NetworkUtils.DEFAULT_TRANSFER_PORT,
            deviceName = _deviceName.value,
            method = method,
            onFileReceived = { _, _, _ -> refreshReceivedFiles() },
        )
        _receivePairingCode.value = auth.pairingCode
        updateReceiveQr(auth.sessionId, auth.token, auth.pairingCode, method)
        discoveryBeacon.startBroadcasting(
            scope = viewModelScope,
            deviceId = selfDeviceId,
            deviceName = _deviceName.value,
            transferPort = NetworkUtils.DEFAULT_TRANSFER_PORT,
            method = method,
        )
    }

    fun refreshReceiveQr() {
        val auth = transferEngine.currentAuth ?: run {
            startReceiveMode()
            return
        }
        refreshCapabilities()
        val method = _capabilities.value.recommendedMethod.takeIf { it != ConnectionMethod.NONE }
            ?: ConnectionMethod.LOCAL_WIFI
        updateReceiveQr(auth.sessionId, auth.token, auth.pairingCode, method)
    }

    private fun updateReceiveQr(sessionId: String, token: String, code: String, method: ConnectionMethod) {
        val ip = NetworkUtils.getBestLocalIpAddress() ?: "0.0.0.0"
        val payload = PairingPayload(
            version = 1,
            host = ip,
            port = NetworkUtils.DEFAULT_TRANSFER_PORT,
            sessionId = sessionId,
            token = token,
            method = method,
            deviceName = _deviceName.value,
            pairingCode = code,
        )
        _receiveQrPayload.value = PairingManager.encodePayload(payload)
    }

    fun stopReceiveMode() {
        discoveryBeacon.stopBroadcasting()
        hotspotManager.stopLocalHotspot()
        transferEngine.stopReceivingServer()
    }

    fun acceptIncomingTransfer(accept: Boolean) {
        transferEngine.respondToIncomingRequest(accept)
        if (accept) {
            _currentScreen.value = AppScreen.TRANSFER
        }
    }

    fun startLocalHotspot() {
        hotspotManager.startLocalHotspot()
    }

    fun stopLocalHotspot() {
        hotspotManager.stopLocalHotspot()
    }

    fun setCategory(category: FileCategory) {
        _activeCategory.value = category
        if (category == FileCategory.APPS && _installedApps.value.isEmpty()) {
            loadInstalledApps()
        }
    }

    fun setSortOrder(order: SortOrder) {
        _sortOrder.value = order
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun addPickedUris(uris: List<Uri>, category: FileCategory? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val resolved = fileBrowserManager.resolveItemsFromUris(uris, category)
            _selectedItems.update { existing ->
                val seen = existing.map { it.uri to it.name }.toSet()
                existing + resolved.filterNot { (it.uri to it.name) in seen }
            }
            httpServer.updateSharedItems(_selectedItems.value)
        }
    }

    fun addPickedFolder(treeUri: Uri) {
        viewModelScope.launch {
            val items = fileBrowserManager.resolveItemsFromFolderTree(treeUri)
            if (items.isEmpty()) {
                postMessage("No files found inside the selected folder.")
            } else {
                _selectedItems.update { it + items }
                httpServer.updateSharedItems(_selectedItems.value)
                postMessage("Added ${items.size} file(s) from folder.")
            }
        }
    }

    fun toggleInstalledApp(bundle: AppPackageBundle) {
        val current = _selectedItems.value
        val alreadySelected = current.any { it.packageName == bundle.packageName }
        val updated = if (alreadySelected) {
            current.filterNot { it.packageName == bundle.packageName }
        } else {
            current + apkManager.buildGroupedTransferItems(bundle)
        }
        _selectedItems.value = updated
        httpServer.updateSharedItems(updated)
    }

    fun removeSelectedItem(itemId: String) {
        _selectedItems.update { it.filterNot { item -> item.id == itemId } }
        httpServer.updateSharedItems(_selectedItems.value)
    }

    fun clearSelectedItems() {
        _selectedItems.value = emptyList()
        httpServer.updateSharedItems(emptyList())
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            _appsLoading.value = true
            _installedApps.value = apkManager.getInstalledAppBundles()
            _appsLoading.value = false
        }
    }

    fun startSending() {
        val target = _selectedTarget.value ?: run {
            postMessage("Pair with a receiving device first (QR or Manual IP).")
            return
        }
        val items = _selectedItems.value
        if (items.isEmpty()) {
            postMessage("Select at least one file, folder, or app to send.")
            return
        }
        _currentScreen.value = AppScreen.TRANSFER
        viewModelScope.launch {
            if (target.method == ConnectionMethod.BLUETOOTH && target.bluetoothAddress != null) {
                val first = items.first()
                bluetoothManager.sendSingleStream(
                    address = target.bluetoothAddress,
                    fileName = first.name,
                    sizeBytes = first.sizeBytes,
                    inputProvider = {
                        first.uri?.let { appContext.contentResolver.openInputStream(it) }
                            ?: first.localPath?.let { java.io.FileInputStream(it) }
                    },
                    onProgress = {},
                ).onSuccess {
                    postMessage("Bluetooth transfer finished.")
                }.onFailure {
                    postMessage("Bluetooth failed: ${it.message}")
                }
            } else {
                transferEngine.sendFiles(
                    host = target.host,
                    port = target.port,
                    sessionId = target.sessionId,
                    authSecret = target.authSecret,
                    isPairingCodeAuth = target.isPairingCodeAuth,
                    senderName = _deviceName.value,
                    peerName = target.deviceName,
                    method = target.method,
                    items = items,
                )
            }
        }
    }

    fun startHttpHost() {
        httpServer.updateSharedItems(_selectedItems.value)
        httpServer.start(
            scope = viewModelScope,
            port = NetworkUtils.DEFAULT_HTTP_PORT,
            onUploaded = { refreshReceivedFiles() },
        )
    }

    fun stopHttpHost() {
        httpServer.stop()
    }

    fun refreshReceivedFiles() {
        _receivedFiles.value = fileBrowserManager.listReceivedFiles()
    }

    fun openReceivedFile(path: String) {
        fileBrowserManager.openFileSafely(path).onFailure {
            postMessage(it.message ?: "No app available to open this file.")
        }
    }

    fun deleteReceivedFile(path: String) {
        if (fileBrowserManager.deleteReceivedFile(path)) {
            refreshReceivedFiles()
        }
    }

    fun installReceivedBundle(bundle: ReceivedAppBundle) {
        viewModelScope.launch {
            apkManager.installApkBundle(bundle.apkPaths, bundle.packageName)
                .onFailure { postMessage(it.message ?: "Could not start APK installer.") }
        }
    }

    fun installSingleApk(path: String) {
        viewModelScope.launch {
            apkManager.installApkBundle(listOf(path))
                .onFailure { postMessage(it.message ?: "Could not start APK installer.") }
        }
    }

    fun restoreObbForBundle(bundle: ReceivedAppBundle) {
        viewModelScope.launch {
            val result = obbManager.restoreObbFilesDirect(bundle.packageName, bundle.obbPaths)
            if (result.requiresManualSafAccess) {
                _pendingObbRestoreBundle.value = bundle
            }
            postMessage(result.message)
        }
    }

    fun restoreObbViaSafTree(treeUri: Uri) {
        val bundle = _pendingObbRestoreBundle.value ?: return
        viewModelScope.launch {
            val result = obbManager.restoreObbViaSafTree(treeUri, bundle.packageName, bundle.obbPaths)
            _pendingObbRestoreBundle.value = null
            postMessage(result.message)
        }
    }

    fun dismissTransferScreen() {
        val active = transferState.value.status
        if (active == com.example.core.TransferStatus.COMPLETED ||
            active == com.example.core.TransferStatus.FAILED ||
            active == com.example.core.TransferStatus.CANCELLED
        ) {
            transferEngine.resetState()
        }
        _currentScreen.value = if (_currentScreen.value == AppScreen.TRANSFER) AppScreen.HOME else _currentScreen.value
    }

    private fun mergeDevices(
        existing: List<DiscoveredDevice>,
        incoming: List<DiscoveredDevice>,
    ): List<DiscoveredDevice> {
        val map = LinkedHashMap<String, DiscoveredDevice>()
        existing.forEach { map[it.id] = it }
        incoming.forEach { map[it.id] = it }
        return map.values.toList()
    }

    override fun onCleared() {
        super.onCleared()
        stopDiscovery()
        stopReceiveMode()
        stopHttpHost()
        bluetoothManager.stopServer()
    }
}
