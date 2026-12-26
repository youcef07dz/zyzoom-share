package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.apkmanager.PackageInstallResultReceiver
import com.example.core.AppScreen
import com.example.ui.ZyzoomViewModel
import com.example.ui.components.ShareAppBottomSheet
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HttpHostScreen
import com.example.ui.screens.ReceiveScreen
import com.example.ui.screens.SendApkScreen
import com.example.ui.screens.SendScreen
import com.example.ui.screens.TransferScreen
import com.example.ui.theme.ZyzoomShareTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ZyzoomShareTheme {
                val vm: ZyzoomViewModel = viewModel()
                val screen by vm.currentScreen.collectAsStateWithLifecycle()
                val deviceName by vm.deviceName.collectAsStateWithLifecycle()
                val capabilities by vm.capabilities.collectAsStateWithLifecycle()
                val discoveredDevices by vm.discoveredDevices.collectAsStateWithLifecycle()
                val selectedTarget by vm.selectedTarget.collectAsStateWithLifecycle()
                val selectedItems by vm.selectedItems.collectAsStateWithLifecycle()
                val installedApps by vm.installedApps.collectAsStateWithLifecycle()
                val appsLoading by vm.appsLoading.collectAsStateWithLifecycle()
                val activeCategory by vm.activeCategory.collectAsStateWithLifecycle()
                val sortOrder by vm.sortOrder.collectAsStateWithLifecycle()
                val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
                val receiveQrPayload by vm.receiveQrPayload.collectAsStateWithLifecycle()
                val receivePairingCode by vm.receivePairingCode.collectAsStateWithLifecycle()
                val receivedFiles by vm.receivedFiles.collectAsStateWithLifecycle()
                val transferState by vm.transferState.collectAsStateWithLifecycle()
                val incomingRequest by vm.incomingRequest.collectAsStateWithLifecycle()
                val wifiDirectState by vm.wifiDirectState.collectAsStateWithLifecycle()
                val hotspotState by vm.hotspotState.collectAsStateWithLifecycle()
                val httpStatus by vm.httpHostStatus.collectAsStateWithLifecycle()
                val statusToast by vm.statusToast.collectAsStateWithLifecycle()
                val installEvent by vm.installEvent.collectAsStateWithLifecycle()
                val pendingObbBundle by vm.pendingObbRestoreBundle.collectAsStateWithLifecycle()
                val showShareAppSheet by vm.showShareAppSheet.collectAsStateWithLifecycle()
                val selfApkInfo by vm.selfApkInfo.collectAsStateWithLifecycle()
                val isPreparingSelfApk by vm.isPreparingSelfApk.collectAsStateWithLifecycle()
                val isHotspotSharingApp by vm.isHotspotSharingApp.collectAsStateWithLifecycle()
                val companionSuggestions by vm.companionSuggestions.collectAsStateWithLifecycle()

                val snackbarHostState = remember { SnackbarHostState() }

                val obbSafLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocumentTree(),
                ) { uri ->
                    uri?.let { vm.restoreObbViaSafTree(it) }
                }

                LaunchedEffect(pendingObbBundle) {
                    if (pendingObbBundle != null) {
                        obbSafLauncher.launch(null)
                    }
                }

                LaunchedEffect(statusToast) {
                    statusToast?.let {
                        snackbarHostState.showSnackbar(it)
                        vm.clearStatusMessage()
                    }
                }

                LaunchedEffect(installEvent) {
                    installEvent?.let {
                        snackbarHostState.showSnackbar(it.message)
                        PackageInstallResultReceiver.clearEvent()
                    }
                }

                // Ensure system Back returns cleanly from every secondary screen and stops active servers/discovery.
                BackHandler(enabled = screen != AppScreen.HOME) {
                    if (screen == AppScreen.TRANSFER) {
                        vm.dismissTransferScreen()
                    } else {
                        vm.navigateHome()
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        Crossfade(targetState = screen, label = "screen_transition") { current ->
                            when (current) {
                                AppScreen.HOME -> HomeScreen(
                                    deviceName = deviceName,
                                    capabilities = capabilities,
                                    onSendClick = { vm.openSend() },
                                    onSendApkClick = { vm.openSendApk() },
                                    onReceiveClick = { vm.openReceive() },
                                    onHttpHostClick = { vm.openHttpHost() },
                                    onShareAppClick = { vm.openShareAppSheet() },
                                )
                                AppScreen.SEND_APK -> SendApkScreen(
                                    installedApps = installedApps,
                                    appsLoading = appsLoading,
                                    selectedItems = selectedItems,
                                    companionSuggestions = companionSuggestions,
                                    apkManager = vm.apkManager,
                                    onBack = { vm.navigateHome() },
                                    onRefreshApps = { vm.loadInstalledApps() },
                                    onToggleApp = { vm.toggleInstalledApp(it) },
                                    onAddObbUris = { vm.addPickedObbUris(it) },
                                    onAddSuggestedItems = { vm.addSuggestedItems(it) },
                                    onShareSelectedDirect = { vm.shareSelectedApksViaSystem() },
                                    onContinueToSend = { vm.openSend() },
                                )
                                AppScreen.SEND -> SendScreen(
                                    discoveredDevices = discoveredDevices,
                                    selectedTarget = selectedTarget,
                                    selectedItems = selectedItems,
                                    installedApps = installedApps,
                                    appsLoading = appsLoading,
                                    companionSuggestions = companionSuggestions,
                                    activeCategory = activeCategory,
                                    sortOrder = sortOrder,
                                    searchQuery = searchQuery,
                                    wifiDirectState = wifiDirectState,
                                    apkManager = vm.apkManager,
                                    onBack = { vm.navigateHome() },
                                    onRefreshDiscovery = { vm.startDiscovery() },
                                    onConnectWifiDirectPeer = { vm.connectViaWifiDirectPeer(it) },
                                    onSelectBluetoothTarget = { vm.selectBluetoothTarget(it) },
                                    onSelectLanDevice = {},
                                    onQrScanned = { vm.applyQrPairing(it) },
                                    onManualPair = { ip, port, code -> vm.applyManualPairing(ip, port, code) },
                                    onClearTarget = { vm.clearSelectedTarget() },
                                    onCategorySelected = { vm.setCategory(it) },
                                    onSortChanged = { vm.setSortOrder(it) },
                                    onSearchChanged = { vm.setSearchQuery(it) },
                                    onAddUris = { uris, cat -> vm.addPickedUris(uris, cat) },
                                    onAddObbUris = { uris -> vm.addPickedObbUris(uris) },
                                    onAddSuggestedItems = { items -> vm.addSuggestedItems(items) },
                                    onAddFolder = { vm.addPickedFolder(it) },
                                    onToggleApp = { vm.toggleInstalledApp(it) },
                                    onRemoveItem = { vm.removeSelectedItem(it) },
                                    onClearItems = { vm.clearSelectedItems() },
                                    onSendClick = { vm.startSending() },
                                )
                                AppScreen.RECEIVE -> ReceiveScreen(
                                    deviceName = deviceName,
                                    capabilities = capabilities,
                                    qrPayload = receiveQrPayload,
                                    pairingCode = receivePairingCode,
                                    hotspotState = hotspotState,
                                    incomingRequest = incomingRequest,
                                    receivedFiles = receivedFiles,
                                    onBack = { vm.navigateHome() },
                                    onRefreshQr = { vm.refreshReceiveQr() },
                                    onStartHotspot = { vm.startLocalHotspot() },
                                    onStopHotspot = { vm.stopLocalHotspot() },
                                    onRespondIncoming = { vm.acceptIncomingTransfer(it) },
                                    onOpenFile = { vm.openReceivedFile(it) },
                                    onInstallApk = { vm.installSingleApk(it) },
                                    onDeleteFile = { vm.deleteReceivedFile(it) },
                                )
                                AppScreen.HTTP_HOST -> HttpHostScreen(
                                    status = httpStatus,
                                    sharedItems = selectedItems,
                                    companionSuggestions = companionSuggestions,
                                    onBack = { vm.navigateHome() },
                                    onStartServer = { vm.startHttpHost() },
                                    onStopServer = { vm.stopHttpHost() },
                                    onAddFiles = { vm.addPickedUris(it) },
                                    onAddObbFiles = { vm.addPickedObbUris(it) },
                                    onAddSuggestedItems = { vm.addSuggestedItems(it) },
                                    onAddFolder = { vm.addPickedFolder(it) },
                                    onRemoveItem = { vm.removeSelectedItem(it) },
                                    onCopiedMessage = { vm.postMessage(it) },
                                )
                                AppScreen.TRANSFER -> TransferScreen(
                                    state = transferState,
                                    onPause = { vm.transferEngine.pause() },
                                    onResume = { vm.transferEngine.resume() },
                                    onCancel = { vm.transferEngine.cancelActiveTransfer() },
                                    onInstallBundle = { vm.installReceivedBundle(it) },
                                    onRestoreObb = { vm.restoreObbForBundle(it) },
                                    onDone = { vm.dismissTransferScreen() },
                                )
                            }
                        }
                    }

                    if (showShareAppSheet) {
                        ShareAppBottomSheet(
                            selfApkInfo = selfApkInfo,
                            isPreparing = isPreparingSelfApk,
                            isHotspotSharing = isHotspotSharingApp,
                            hotspotState = hotspotState,
                            httpStatus = httpStatus,
                            onDismiss = { vm.closeShareAppSheet() },
                            onStartHotspotShare = { vm.startHotspotAppShare() },
                            onStopHotspotShare = { vm.stopHotspotAppShare() },
                            onBluetoothShare = { vm.shareAppViaBluetooth() },
                            onQuickShare = { vm.shareAppViaQuickShare() },
                            onCopiedMessage = { vm.postMessage(it) },
                        )
                    }
                }
            }
        }
    }
}
