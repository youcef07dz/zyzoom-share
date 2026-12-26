package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.R
import com.example.apkmanager.ApkCompanionSuggestion
import com.example.apkmanager.ApkManager
import com.example.core.AppPackageBundle
import com.example.core.ConnectionMethod
import com.example.core.DiscoveredDevice
import com.example.core.FileCategory
import com.example.core.FormatUtils
import com.example.core.PermissionHelper
import com.example.core.SortOrder
import com.example.core.TransferItem
import com.example.ui.PairedTarget
import com.example.ui.components.ApkCompanionSuggestionsSection
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.ZyzoomTopBar
import com.example.wifi.WifiDirectState

@Composable
fun SendScreen(
    discoveredDevices: List<DiscoveredDevice>,
    selectedTarget: PairedTarget?,
    selectedItems: List<TransferItem>,
    installedApps: List<AppPackageBundle>,
    appsLoading: Boolean,
    companionSuggestions: List<ApkCompanionSuggestion>,
    activeCategory: FileCategory,
    sortOrder: SortOrder,
    searchQuery: String,
    wifiDirectState: WifiDirectState,
    apkManager: ApkManager,
    onBack: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onConnectWifiDirectPeer: (DiscoveredDevice) -> Unit,
    onSelectBluetoothTarget: (DiscoveredDevice) -> Unit,
    onSelectLanDevice: (DiscoveredDevice) -> Unit,
    onQrScanned: (String) -> Boolean,
    onManualPair: (String, String, String) -> String?,
    onClearTarget: () -> Unit,
    onCategorySelected: (FileCategory) -> Unit,
    onSortChanged: (SortOrder) -> Unit,
    onSearchChanged: (String) -> Unit,
    onAddUris: (List<android.net.Uri>, FileCategory?) -> Unit,
    onAddObbUris: (List<android.net.Uri>) -> Unit,
    onAddSuggestedItems: (List<TransferItem>) -> Unit,
    onAddFolder: (android.net.Uri) -> Unit,
    onToggleApp: (AppPackageBundle) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearItems: () -> Unit,
    onSendClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showQrScanner by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("49880") }
    var manualCode by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) showQrScanner = true
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50),
    ) { uris ->
        onAddUris(uris, activeCategory.takeIf { it == FileCategory.PHOTOS || it == FileCategory.VIDEOS })
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        onAddUris(uris, activeCategory.takeIf { it != FileCategory.APPS })
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        uri?.let { onAddFolder(it) }
    }

    val obbPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        onAddObbUris(uris)
    }

    val nearbyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onRefreshDiscovery()
    }

    val filteredApps = remember(installedApps, searchQuery, sortOrder) {
        installedApps
            .filter {
                searchQuery.isBlank() ||
                    it.appName.contains(searchQuery, ignoreCase = true) ||
                    it.packageName.contains(searchQuery, ignoreCase = true)
            }
            .let { list ->
                when (sortOrder) {
                    SortOrder.NAME -> list.sortedBy { it.appName.lowercase() }
                    SortOrder.SIZE -> list.sortedByDescending { it.totalSizeBytes }
                    SortOrder.DATE -> list.sortedByDescending { it.versionCode }
                }
            }
    }

    val filteredItems = remember(selectedItems, searchQuery, sortOrder) {
        selectedItems
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
            .let { list ->
                when (sortOrder) {
                    SortOrder.NAME -> list.sortedBy { it.name.lowercase() }
                    SortOrder.SIZE -> list.sortedByDescending { it.sizeBytes }
                    SortOrder.DATE -> list.sortedByDescending { it.lastModifiedMs }
                }
            }
    }

    val totalSelectedBytes = remember(selectedItems) { selectedItems.sumOf { it.sizeBytes } }

    Column(modifier = modifier.fillMaxSize()) {
        ZyzoomTopBar(
            title = "Send Files",
            subtitle = if (selectedTarget != null) {
                "Paired: ${selectedTarget.deviceName}"
            } else {
                "Pair a receiver, then pick files"
            },
            onBack = onBack,
            trailing = {
                IconButton(
                    onClick = {
                        if (!PermissionHelper.hasWifiDiscoveryPermission(context)) {
                            nearbyPermLauncher.launch(PermissionHelper.requiredNearbyPermissions().toTypedArray())
                        } else {
                            onRefreshDiscovery()
                        }
                    },
                    modifier = Modifier.testTag("send_refresh_discovery_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh nearby devices")
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Pairing controls
            item {
                if (selectedTarget != null) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedTarget.deviceName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = buildString {
                                        append(selectedTarget.method.displayName)
                                        if (selectedTarget.host.isNotBlank()) {
                                            append(" • ${selectedTarget.host}:${selectedTarget.port}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                )
                            }
                            IconButton(
                                onClick = onClearTarget,
                                modifier = Modifier.testTag("send_clear_target_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Change receiver",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                if (PermissionHelper.hasCameraPermission(context)) {
                                    showQrScanner = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("send_scan_qr_button"),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.scan_qr))
                        }
                        OutlinedButton(
                            onClick = {
                                manualError = null
                                showManualDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("send_manual_pair_button"),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Manual IP")
                        }
                    }
                }
            }

            // 2. Nearby discovered devices (LAN UDP + Wi-Fi Direct + paired Bluetooth)
            if (selectedTarget == null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Nearby Devices",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    })
                                }
                            },
                        ) {
                            Text("Wi-Fi Settings")
                        }
                    }
                    if (!wifiDirectState.statusMessage.isNullOrBlank()) {
                        Text(
                            text = wifiDirectState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (discoveredDevices.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(34.dp),
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.no_devices_found),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(discoveredDevices, key = { it.id }) { dev ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    when (dev.method) {
                                        ConnectionMethod.WIFI_DIRECT -> onConnectWifiDirectPeer(dev)
                                        ConnectionMethod.BLUETOOTH -> onSelectBluetoothTarget(dev)
                                        else -> {
                                            manualIp = dev.host
                                            manualPort = dev.port.toString()
                                            manualError = null
                                            showManualDialog = true
                                            onSelectLanDevice(dev)
                                        }
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (dev.method == ConnectionMethod.BLUETOOTH) {
                                        Icons.Rounded.Bluetooth
                                    } else Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dev.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (dev.host.isNotBlank()) {
                                            "${dev.method.shortLabel} • ${dev.host}"
                                        } else dev.method.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = "Pair",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            // 3. File Browser categories + quick pickers
            item {
                Text(
                    text = "Select Content",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FileCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = activeCategory == cat,
                            onClick = { onCategorySelected(cat) },
                            label = { Text(cat.label) },
                            modifier = Modifier.testTag("category_${cat.name.lowercase()}"),
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val type = when (activeCategory) {
                                FileCategory.PHOTOS -> ActivityResultContracts.PickVisualMedia.ImageOnly
                                FileCategory.VIDEOS -> ActivityResultContracts.PickVisualMedia.VideoOnly
                                else -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                            }
                            photoPickerLauncher.launch(PickVisualMediaRequest(type))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pick_media_button"),
                    ) {
                        Icon(Icons.Rounded.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Media")
                    }
                    OutlinedButton(
                        onClick = {
                            val mime = when (activeCategory) {
                                FileCategory.MUSIC -> arrayOf("audio/*")
                                FileCategory.DOCUMENTS -> arrayOf("application/pdf", "text/*", "application/msword", "application/*")
                                FileCategory.APPS -> arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                                else -> arrayOf("*/*")
                            }
                            documentPickerLauncher.launch(mime)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pick_files_button"),
                    ) {
                        Icon(Icons.Rounded.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Files")
                    }
                    OutlinedButton(
                        onClick = { folderPickerLauncher.launch(null) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pick_folder_button"),
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Folder")
                    }
                }
            }

            // Companion Split APK & OBB suggestions when an APK is selected
            if (companionSuggestions.isNotEmpty()) {
                item {
                    ApkCompanionSuggestionsSection(
                        suggestions = companionSuggestions,
                        onAddSuggestedItems = onAddSuggestedItems,
                        onPickObbManually = { obbPickerLauncher.launch(arrayOf("*/*")) },
                    )
                }
            }

            // Search & Sort controls
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChanged,
                    placeholder = { Text("Search files or apps…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("send_search_input"),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Sort:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SortOrder.entries.forEach { order ->
                        FilterChip(
                            selected = sortOrder == order,
                            onClick = { onSortChanged(order) },
                            label = { Text(order.label) },
                        )
                    }
                }
            }

            // 4. Apps (Base + Split APK + OBB) browser when APPS category is active
            if (activeCategory == FileCategory.APPS) {
                if (appsLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isSelected = selectedItems.any { it.packageName == app.packageName }
                        val iconBitmap = remember(app.packageName) {
                            apkManager.loadAppIcon(app.packageName)?.toBitmap(96, 96)?.asImageBitmap()
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleApp(app) },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (iconBitmap != null) {
                                    Image(
                                        bitmap = iconBitmap,
                                        contentDescription = app.appName,
                                        modifier = Modifier.size(40.dp),
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Android,
                                        contentDescription = app.appName,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(36.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.appName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append("v${app.versionName} • ${FormatUtils.formatBytes(app.totalSizeBytes)}")
                                            if (app.isSplitApp) append(" • Split (${app.splitApkPaths.size + 1})")
                                            if (app.hasObb) append(" • +OBB")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { onToggleApp(app) },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Selected transfer queue summary
            if (filteredItems.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Queue (${selectedItems.size})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        TextButton(onClick = onClearItems) {
                            Text("Clear all")
                        }
                    }
                }
                items(filteredItems, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = when {
                                    item.packageName != null -> Icons.Rounded.Android
                                    item.category == FileCategory.FOLDERS -> Icons.Rounded.Folder
                                    else -> Icons.Rounded.InsertDriveFile
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(FormatUtils.formatBytes(item.sizeBytes))
                                        if (item.isSplitApkComponent) append(" • Split part")
                                        if (item.isObbFile) append(" • OBB")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onRemoveItem(item.id) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove ${item.name}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }

        // Sticky bottom send bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "${selectedItems.size} selected",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = FormatUtils.formatBytes(totalSelectedBytes),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Button(
                    onClick = onSendClick,
                    enabled = selectedItems.isNotEmpty() && selectedTarget != null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("send_start_transfer_button"),
                ) {
                    Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Send Now")
                }
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onScanned = { raw ->
                showQrScanner = false
                onQrScanned(raw)
            },
            onDismiss = { showQrScanner = false },
        )
    }

    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text(stringResource(R.string.manual_pairing)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("Receiver IP Address") },
                        placeholder = { Text("192.168.43.1") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_ip_input"),
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it },
                        label = { Text("Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_port_input"),
                    )
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it.take(6) },
                        label = { Text("6-Digit Pairing Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_code_input"),
                    )
                    if (!manualError.isNullOrBlank()) {
                        Text(
                            text = manualError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val err = onManualPair(manualIp, manualPort, manualCode)
                        if (err == null) {
                            showManualDialog = false
                        } else {
                            manualError = err
                        }
                    },
                    modifier = Modifier.testTag("manual_pair_confirm_button"),
                ) {
                    Text(stringResource(R.string.connect))
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
