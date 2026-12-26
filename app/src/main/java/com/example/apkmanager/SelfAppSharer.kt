package com.example.apkmanager

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.core.FileCategory
import com.example.core.TransferItem
import com.example.security.SecurityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class SelfApkInfo(
    val file: File,
    val contentUri: Uri,
    val versionName: String,
    val sizeBytes: Long,
)

/**
 * Prepares Zyzoom Share's own APK (from ApplicationInfo.sourceDir) into a clean FileProvider-accessible
 * cache copy and launches real Android intents for Bluetooth, Quick Share, or generic sharing,
 * as well as exposing it as a TransferItem for Hotspot / HTTP Host browser downloads.
 */
class SelfAppSharer(private val context: Context) {
    private val appContext = context.applicationContext

    suspend fun prepareSelfApk(): Result<SelfApkInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val appInfo = appContext.applicationInfo
            val srcApk = File(appInfo.sourceDir)
            require(srcApk.exists() && srcApk.length() > 0L) {
                "Could not locate installed Zyzoom Share APK."
            }

            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    appContext.packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            }
            val versionName = SecurityManager.sanitizeFileName(pkgInfo.versionName ?: "1.0")

            val cacheDir = File(appContext.cacheDir, "transfer_cache").apply { mkdirs() }
            val outApk = File(cacheDir, "ZyzoomShare-$versionName.apk")

            // Copy only if missing or size/timestamp changed
            if (!outApk.exists() || outApk.length() != srcApk.length()) {
                FileInputStream(srcApk).use { input ->
                    FileOutputStream(outApk).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
            }

            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                outApk,
            )

            SelfApkInfo(
                file = outApk,
                contentUri = uri,
                versionName = versionName,
                sizeBytes = outApk.length(),
            )
        }
    }

    fun toTransferItem(info: SelfApkInfo): TransferItem = TransferItem(
        id = "self_zyzoom_apk",
        name = info.file.name,
        relativePath = info.file.name,
        sizeBytes = info.sizeBytes,
        mimeType = APK_MIME_TYPE,
        localPath = info.file.absolutePath,
        category = FileCategory.APPS,
        lastModifiedMs = info.file.lastModified(),
        packageName = appContext.packageName,
    )

    /**
     * Shares Zyzoom Share APK via Bluetooth OPP if available, otherwise falls back to system chooser.
     */
    fun shareViaBluetooth(info: SelfApkInfo): Result<String> {
        val btIntent = Intent(Intent.ACTION_SEND).apply {
            type = APK_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, info.contentUri)
            putExtra(Intent.EXTRA_SUBJECT, "Zyzoom Share v${info.versionName}")
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (btIntent.resolveActivity(appContext.packageManager) != null) {
            runCatching {
                appContext.startActivity(btIntent)
                "Opening Bluetooth sender…"
            }
        } else {
            shareViaSystemChooser(info, "Send Zyzoom Share via Bluetooth")
        }
    }

    /**
     * Targets Android Quick Share (Google Play Services / Samsung Quick Share) directly when present,
     * falling back gracefully to the Android system share sheet with Quick Share at the top.
     */
    fun shareViaQuickShare(info: SelfApkInfo): Result<String> {
        val candidates = listOf(
            "com.google.android.gms",
            "com.samsung.android.app.sharelive",
            "com.google.android.apps.nbu.files",
        )
        for (pkg in candidates) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = APK_MIME_TYPE
                putExtra(Intent.EXTRA_STREAM, info.contentUri)
                putExtra(Intent.EXTRA_SUBJECT, "Zyzoom Share v${info.versionName}")
                setPackage(pkg)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(appContext.packageManager) != null) {
                val launched = runCatching { appContext.startActivity(intent) }
                if (launched.isSuccess) {
                    return Result.success("Opening Quick Share…")
                }
            }
        }
        return shareViaSystemChooser(info, "Send Zyzoom Share with Quick Share")
    }

    fun shareViaSystemChooser(info: SelfApkInfo, title: String = "Send Zyzoom Share APK"): Result<String> {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = APK_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, info.contentUri)
            putExtra(Intent.EXTRA_SUBJECT, "Zyzoom Share v${info.versionName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            appContext.startActivity(chooser)
            "Select Quick Share, Bluetooth, or another app to send."
        }
    }

    companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
