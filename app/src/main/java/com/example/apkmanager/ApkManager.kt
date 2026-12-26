package com.example.apkmanager

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.core.AppPackageBundle
import com.example.core.FileCategory
import com.example.core.TransferItem
import com.example.obbmanager.ObbManager
import com.example.security.SecurityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/**
 * Discovers launcher-visible installed apps via scoped <queries>, gathers base + split APKs + OBB files,
 * and installs regular or split APK bundles together via Android PackageInstaller sessions.
 */
class ApkManager(
    private val context: Context,
    private val obbManager: ObbManager,
) {
    private val appContext = context.applicationContext
    private val pm: PackageManager = appContext.packageManager

    suspend fun getInstalledAppBundles(): List<AppPackageBundle> = withContext(Dispatchers.IO) {
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val seenPackages = HashSet<String>()
        val bundles = mutableListOf<AppPackageBundle>()

        for (ri in resolveInfos) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seenPackages.add(pkg)) continue
            runCatching {
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }

                val baseApk = appInfo.sourceDir ?: return@runCatching
                val splits = appInfo.splitSourceDirs?.toList().orEmpty().filter { File(it).exists() }
                val obbs = obbManager.findObbFilesForPackage(pkg).map { it.absolutePath }
                val totalSize = (listOf(baseApk) + splits + obbs).sumOf { path ->
                    File(path).takeIf { it.exists() }?.length() ?: 0L
                }
                val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }
                val label = pm.getApplicationLabel(appInfo).toString()

                bundles += AppPackageBundle(
                    packageName = pkg,
                    appName = label,
                    versionName = pkgInfo.versionName ?: "1.0",
                    versionCode = versionCode,
                    baseApkPath = baseApk,
                    splitApkPaths = splits,
                    obbPaths = obbs,
                    totalSizeBytes = totalSize,
                    isSplitApp = splits.isNotEmpty(),
                    hasObb = obbs.isNotEmpty(),
                )
            }
        }
        bundles.sortedBy { it.appName.lowercase() }
    }

    fun loadAppIcon(packageName: String): Drawable? {
        return runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
    }

    /**
     * Converts an installed app (base APK + required split APKs + accessible OBB expansion files)
     * into one grouped list of TransferItems preserving directory structure.
     */
    fun buildGroupedTransferItems(bundle: AppPackageBundle): List<TransferItem> {
        val groupId = "app_${bundle.packageName}_${System.currentTimeMillis()}"
        val folderRoot = "Apps/${SecurityManager.sanitizeFileName(bundle.appName)}_${bundle.packageName}"
        val items = mutableListOf<TransferItem>()

        val baseFile = File(bundle.baseApkPath)
        if (baseFile.exists()) {
            items += TransferItem(
                id = UUID.randomUUID().toString(),
                name = "base.apk",
                relativePath = "$folderRoot/base.apk",
                sizeBytes = baseFile.length(),
                mimeType = "application/vnd.android.package-archive",
                localPath = baseFile.absolutePath,
                category = FileCategory.APPS,
                lastModifiedMs = baseFile.lastModified(),
                packageName = bundle.packageName,
                isSplitApkComponent = bundle.isSplitApp,
                groupId = groupId,
                groupDisplayName = bundle.appName,
            )
        }

        bundle.splitApkPaths.forEachIndexed { idx, splitPath ->
            val splitFile = File(splitPath)
            if (splitFile.exists()) {
                val cleanName = SecurityManager.sanitizeFileName(splitFile.name.ifBlank { "split_$idx.apk" })
                items += TransferItem(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    relativePath = "$folderRoot/$cleanName",
                    sizeBytes = splitFile.length(),
                    mimeType = "application/vnd.android.package-archive",
                    localPath = splitFile.absolutePath,
                    category = FileCategory.APPS,
                    lastModifiedMs = splitFile.lastModified(),
                    packageName = bundle.packageName,
                    isSplitApkComponent = true,
                    groupId = groupId,
                    groupDisplayName = bundle.appName,
                )
            }
        }

        bundle.obbPaths.forEach { obbPath ->
            val obbFile = File(obbPath)
            if (obbFile.exists()) {
                val cleanName = SecurityManager.sanitizeFileName(obbFile.name)
                items += TransferItem(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    relativePath = "Android/obb/${bundle.packageName}/$cleanName",
                    sizeBytes = obbFile.length(),
                    mimeType = "application/octet-stream",
                    localPath = obbFile.absolutePath,
                    category = FileCategory.APPS,
                    lastModifiedMs = obbFile.lastModified(),
                    packageName = bundle.packageName,
                    isObbFile = true,
                    groupId = groupId,
                    groupDisplayName = bundle.appName,
                )
            }
        }

        return items
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            pm.canRequestPackageInstalls()
        } else true
    }

    fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${appContext.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(intent) }
        }
    }

    /**
     * Installs one or multiple APKs (base + splits) together atomically via PackageInstaller.
     * Always prompts the user via the system installer dialog.
     */
    suspend fun installApkBundle(apkPaths: List<String>, packageNameHint: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (apkPaths.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("No APK files provided for installation."))
            }
            val validFiles = apkPaths.map { File(it) }.filter { it.exists() && it.length() > 0L }
            if (validFiles.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("APK files are missing on disk."))
            }
            if (!canRequestPackageInstalls()) {
                openUnknownSourcesSettings()
                return@withContext Result.failure(
                    SecurityException("Enable 'Install unknown apps' for Zyzoom Share, then tap Install again.")
                )
            }

            val installer = pm.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                if (!packageNameHint.isNullOrBlank()) {
                    setAppPackageName(packageNameHint)
                }
            }

            var sessionId = -1
            var session: PackageInstaller.Session? = null
            try {
                sessionId = installer.createSession(params)
                session = installer.openSession(sessionId)
                val buffer = ByteArray(64 * 1024)

                validFiles.forEachIndexed { idx, apkFile ->
                    val entryName = SecurityManager.sanitizeFileName(apkFile.name.ifBlank { "part_$idx.apk" })
                    session.openWrite(entryName, 0, apkFile.length()).use { out ->
                        FileInputStream(apkFile).use { input ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                out.write(buffer, 0, read)
                            }
                        }
                        session.fsync(out)
                    }
                }

                val callbackIntent = Intent(appContext, PackageInstallResultReceiver::class.java)
                val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    callbackIntent,
                    pendingFlags,
                )
                session.commit(pendingIntent.intentSender)
                Result.success(Unit)
            } catch (e: Exception) {
                if (sessionId >= 0) {
                    runCatching { installer.abandonSession(sessionId) }
                }
                Result.failure(e)
            } finally {
                runCatching { session?.close() }
            }
        }
}
