package com.example.filemanager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.example.core.FileCategory
import com.example.core.FormatUtils
import com.example.core.ReceivedFileRecord
import com.example.core.TransferItem
import com.example.security.SecurityManager
import java.io.File
import java.util.UUID

/**
 * Handles SAF-based zero-broad-permission file and folder picking, metadata resolution,
 * safe app-scoped received file storage, and FileProvider opening.
 */
class FileBrowserManager(private val context: Context) {
    private val appContext = context.applicationContext

    fun getReceivedRootDir(): File {
        val dir = File(appContext.filesDir, "ZyzoomReceived")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getCheckpointDir(): File {
        val dir = File(appContext.cacheDir, "transfer_checkpoints")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun resolveItemsFromUris(uris: List<Uri>, forcedCategory: FileCategory? = null): List<TransferItem> {
        val cr = appContext.contentResolver
        return uris.mapNotNull { uri ->
            runCatching {
                var name = "file_${System.currentTimeMillis()}"
                var size = 0L
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
                val mime = cr.getType(uri) ?: FormatUtils.guessMimeType(name)
                val category = forcedCategory ?: FormatUtils.categorizeFile(name, mime)
                TransferItem(
                    id = UUID.randomUUID().toString(),
                    name = SecurityManager.sanitizeFileName(name),
                    relativePath = SecurityManager.sanitizeFileName(name),
                    sizeBytes = size.coerceAtLeast(0L),
                    mimeType = mime,
                    uri = uri,
                    category = category,
                    lastModifiedMs = System.currentTimeMillis(),
                )
            }.getOrNull()
        }
    }

    fun resolveItemsFromFolderTree(treeUri: Uri): List<TransferItem> {
        val root = DocumentFile.fromTreeUri(appContext, treeUri) ?: return emptyList()
        val rootName = SecurityManager.sanitizeFileName(root.name ?: "SharedFolder")
        val collected = mutableListOf<TransferItem>()
        collectDocumentTree(root, rootName, collected, maxFiles = 2000)
        return collected
    }

    private fun collectDocumentTree(
        doc: DocumentFile,
        prefix: String,
        out: MutableList<TransferItem>,
        maxFiles: Int,
    ) {
        if (out.size >= maxFiles) return
        if (doc.isDirectory) {
            doc.listFiles().forEach { child ->
                val childName = SecurityManager.sanitizeFileName(child.name ?: "item")
                val childPath = "$prefix/$childName"
                if (child.isDirectory) {
                    collectDocumentTree(child, childPath, out, maxFiles)
                } else {
                    val mime = child.type ?: FormatUtils.guessMimeType(childName)
                    out += TransferItem(
                        id = UUID.randomUUID().toString(),
                        name = childName,
                        relativePath = childPath,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        mimeType = mime,
                        uri = child.uri,
                        category = FileCategory.FOLDERS,
                        lastModifiedMs = child.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    )
                }
            }
        } else if (doc.isFile) {
            val name = SecurityManager.sanitizeFileName(doc.name ?: "file")
            val mime = doc.type ?: FormatUtils.guessMimeType(name)
            out += TransferItem(
                id = UUID.randomUUID().toString(),
                name = name,
                relativePath = prefix,
                sizeBytes = doc.length().coerceAtLeast(0L),
                mimeType = mime,
                uri = doc.uri,
                category = FileCategory.FOLDERS,
                lastModifiedMs = doc.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
        }
    }

    fun listReceivedFiles(): List<ReceivedFileRecord> {
        val root = getReceivedRootDir()
        if (!root.exists()) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".part") }
            .map { file ->
                val rel = file.relativeTo(root).path.replace('\\', '/')
                val ext = file.extension.lowercase()
                ReceivedFileRecord(
                    path = file.absolutePath,
                    name = file.name,
                    relativePath = rel,
                    sizeBytes = file.length(),
                    receivedAtMs = file.lastModified(),
                    sha256Verified = true,
                    mimeType = FormatUtils.guessMimeType(file.name),
                    isApk = ext == "apk",
                    isObb = ext == "obb",
                )
            }
            .sortedByDescending { it.receivedAtMs }
            .toList()
    }

    fun openFileSafely(filePath: String): Result<Unit> {
        val file = File(filePath)
        if (!file.exists()) {
            return Result.failure(IllegalStateException("File no longer exists on disk."))
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file,
            )
            val mime = FormatUtils.guessMimeType(file.name)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(Intent.createChooser(intent, "Open ${file.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }

    fun deleteReceivedFile(filePath: String): Boolean {
        val file = File(filePath)
        val root = getReceivedRootDir()
        return runCatching {
            if (file.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
                file.delete()
            } else false
        }.getOrDefault(false)
    }

    fun openReceivedFolderHint(): Result<Unit> {
        return runCatching {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }
}
