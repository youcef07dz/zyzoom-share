package com.example.core

import android.net.Uri
import android.os.Build

enum class ConnectionMethod(val displayName: String, val shortLabel: String, val priority: Int) {
    WIFI_DIRECT("Wi-Fi Direct", "Wi-Fi Direct", 1),
    LOCAL_WIFI("Local Wi-Fi", "Wi-Fi LAN", 2),
    HOTSPOT("Local Hotspot", "Hotspot", 3),
    BLUETOOTH("Bluetooth", "Bluetooth", 4),
    NONE("No connection", "Offline", 99),
}

enum class TransferDirection {
    SENDING,
    RECEIVING,
}

enum class TransferStatus {
    IDLE,
    CONNECTING,
    AWAITING_APPROVAL,
    TRANSFERRING,
    PAUSED,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class FileCategory(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    MUSIC("Music"),
    DOCUMENTS("Docs"),
    DOWNLOADS("Downloads"),
    APPS("Apps"),
    FOLDERS("Folders"),
    OTHER("Other"),
}

enum class SortOrder(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Date"),
}

data class TransferItem(
    val id: String,
    val name: String,
    val relativePath: String = name,
    val sizeBytes: Long,
    val mimeType: String = "application/octet-stream",
    val uri: Uri? = null,
    val localPath: String? = null,
    val category: FileCategory = FileCategory.OTHER,
    val lastModifiedMs: Long = System.currentTimeMillis(),
    val packageName: String? = null,
    val isSplitApkComponent: Boolean = false,
    val isObbFile: Boolean = false,
    val groupId: String? = null,
    val groupDisplayName: String? = null,
    val sha256: String? = null,
)

data class AppPackageBundle(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val baseApkPath: String,
    val splitApkPaths: List<String>,
    val obbPaths: List<String>,
    val totalSizeBytes: Long,
    val isSplitApp: Boolean = splitApkPaths.isNotEmpty(),
    val hasObb: Boolean = obbPaths.isNotEmpty(),
)

data class DiscoveredDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val method: ConnectionMethod,
    val pairingCode: String? = null,
    val bluetoothAddress: String? = null,
    val lastSeenMs: Long = System.currentTimeMillis(),
)

data class PairingPayload(
    val version: Int = 1,
    val host: String,
    val port: Int,
    val sessionId: String,
    val token: String,
    val method: ConnectionMethod,
    val deviceName: String = "",
    val pairingCode: String = "",
)

data class IncomingTransferRequest(
    val sessionId: String,
    val senderName: String,
    val method: ConnectionMethod,
    val items: List<TransferItem>,
    val totalBytes: Long,
)

data class FileTransferProgress(
    val itemId: String,
    val name: String,
    val relativePath: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val avgSpeedBytesPerSec: Long,
    val status: TransferStatus,
    val sha256Verified: Boolean = false,
    val localOutputPath: String? = null,
    val errorMessage: String? = null,
    val packageName: String? = null,
    val isSplitApkComponent: Boolean = false,
    val isObbFile: Boolean = false,
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class TransferSessionState(
    val direction: TransferDirection = TransferDirection.SENDING,
    val status: TransferStatus = TransferStatus.IDLE,
    val peerName: String = "",
    val method: ConnectionMethod = ConnectionMethod.NONE,
    val files: List<FileTransferProgress> = emptyList(),
    val currentFileName: String = "",
    val totalBytes: Long = 0L,
    val totalBytesTransferred: Long = 0L,
    val currentSpeedBytesPerSec: Long = 0L,
    val averageSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val errorMessage: String? = null,
    val completedPackageBundles: List<ReceivedAppBundle> = emptyList(),
) {
    val overallProgress: Float
        get() = if (totalBytes > 0L) (totalBytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ReceivedAppBundle(
    val packageName: String,
    val displayName: String,
    val apkPaths: List<String>,
    val obbPaths: List<String>,
    val isSplit: Boolean,
)

data class DeviceCapabilities(
    val hasWifiHardware: Boolean,
    val isWifiEnabled: Boolean,
    val isConnectedToWifi: Boolean,
    val localIpAddress: String?,
    val supportsWifiDirect: Boolean,
    val supportsLocalOnlyHotspot: Boolean,
    val hasBluetoothHardware: Boolean,
    val isBluetoothEnabled: Boolean,
    val hasCamera: Boolean,
    val androidSdkInt: Int = Build.VERSION.SDK_INT,
    val recommendedMethod: ConnectionMethod = ConnectionMethod.NONE,
)

data class ReceivedFileRecord(
    val path: String,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val receivedAtMs: Long,
    val sha256Verified: Boolean,
    val mimeType: String,
    val packageName: String? = null,
    val isApk: Boolean = false,
    val isObb: Boolean = false,
)

enum class AppScreen {
    HOME,
    SEND,
    SEND_APK,
    RECEIVE,
    HTTP_HOST,
    TRANSFER,
}
