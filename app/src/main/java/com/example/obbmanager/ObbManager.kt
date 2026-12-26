package com.example.obbmanager

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.example.security.SecurityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ObbRestoreResult(
    val restoredCount: Int,
    val requiresManualSafAccess: Boolean,
    val message: String,
)

/**
 * Manages detection and restoration of Android/obb/<package.name>/ expansion files.
 * Gracefully handles Android 11+ scoped storage restrictions without claiming impossible access.
 */
class ObbManager(private val context: Context) {
    private val appContext = context.applicationContext

    fun findObbFilesForPackage(packageName: String): List<File> {
        if (packageName.isBlank()) return emptyList()
        return runCatching {
            val baseObbDir = File(Environment.getExternalStorageDirectory(), "Android/obb/$packageName")
            if (baseObbDir.exists() && baseObbDir.canRead()) {
                baseObbDir.listFiles()
                    ?.filter { it.isFile && it.extension.equals("obb", ignoreCase = true) }
                    .orEmpty()
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Attempts direct OBB restoration where OS storage permissions permit (typically Android 7-10).
     * On Android 11+, returns requiresManualSafAccess = true so the UI guides the user through SAF.
     */
    suspend fun restoreObbFilesDirect(packageName: String, sourceObbPaths: List<String>): ObbRestoreResult =
        withContext(Dispatchers.IO) {
            if (sourceObbPaths.isEmpty()) {
                return@withContext ObbRestoreResult(0, false, "No OBB files to restore.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return@withContext ObbRestoreResult(
                    restoredCount = 0,
                    requiresManualSafAccess = true,
                    message = "Android 11+ restricts direct writes to Android/obb/. Select the Android/obb folder using system file access or copy manually from ZyzoomReceived/Android/obb/$packageName/.",
                )
            }
            var copied = 0
            try {
                val targetDir = File(Environment.getExternalStorageDirectory(), "Android/obb/$packageName")
                if (!targetDir.exists()) targetDir.mkdirs()
                if (!targetDir.canWrite()) {
                    return@withContext ObbRestoreResult(
                        restoredCount = 0,
                        requiresManualSafAccess = true,
                        message = "Storage access denied for Android/obb/$packageName/. Restore via system file manager.",
                    )
                }
                val buffer = ByteArray(64 * 1024)
                for (path in sourceObbPaths) {
                    val src = File(path)
                    if (!src.exists()) continue
                    val dst = File(targetDir, SecurityManager.sanitizeFileName(src.name))
                    FileInputStream(src).use { input ->
                        FileOutputStream(dst).use { out ->
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                    copied++
                }
                ObbRestoreResult(copied, false, "Restored $copied OBB file(s) to Android/obb/$packageName/.")
            } catch (_: Exception) {
                ObbRestoreResult(
                    restoredCount = copied,
                    requiresManualSafAccess = true,
                    message = "Could not restore OBB directly. Use system file access to copy to Android/obb/$packageName/.",
                )
            }
        }

    /**
     * Restores OBB files into a user-granted SAF DocumentTree (e.g. Android/obb/).
     */
    suspend fun restoreObbViaSafTree(
        treeUri: Uri,
        packageName: String,
        sourceObbPaths: List<String>,
    ): ObbRestoreResult = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(appContext, treeUri)
            ?: return@withContext ObbRestoreResult(0, true, "Selected folder could not be opened.")
        val pkgDir = rootDoc.findFile(packageName) ?: rootDoc.createDirectory(packageName)
            ?: return@withContext ObbRestoreResult(0, true, "Could not create $packageName inside the selected folder.")
        var copied = 0
        val buffer = ByteArray(64 * 1024)
        for (path in sourceObbPaths) {
            val src = File(path)
            if (!src.exists()) continue
            val cleanName = SecurityManager.sanitizeFileName(src.name)
            pkgDir.findFile(cleanName)?.delete()
            val targetDoc = pkgDir.createFile("application/octet-stream", cleanName) ?: continue
            appContext.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                FileInputStream(src).use { input ->
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        out.write(buffer, 0, read)
                    }
                }
                copied++
            }
        }
        ObbRestoreResult(
            restoredCount = copied,
            requiresManualSafAccess = false,
            message = if (copied > 0) "Restored $copied OBB file(s) for $packageName." else "No OBB files copied.",
        )
    }
}
