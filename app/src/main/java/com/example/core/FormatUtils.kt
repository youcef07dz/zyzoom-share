package com.example.core

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FormatUtils {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB")

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            String.format(Locale.US, "%.0f %s", value, units[digitGroups])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "--"
        if (seconds == 0L) return "Done"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hrs > 0 -> String.format(Locale.US, "%dh %02dm", hrs, mins)
            mins > 0 -> String.format(Locale.US, "%dm %02ds", mins, secs)
            else -> String.format(Locale.US, "%ds", secs)
        }
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "m4a", "aac" -> "audio/aac"
            "pdf" -> "application/pdf"
            "txt", "log", "md" -> "text/plain"
            "json" -> "application/json"
            "zip" -> "application/zip"
            "apk", "apks", "xapk" -> "application/vnd.android.package-archive"
            "obb" -> "application/octet-stream"
            else -> "application/octet-stream"
        }
    }

    fun categorizeFile(fileName: String, mimeType: String): FileCategory {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            mimeType.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic") -> FileCategory.PHOTOS
            mimeType.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm") -> FileCategory.VIDEOS
            mimeType.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "flac", "ogg", "aac") -> FileCategory.MUSIC
            ext in setOf("apk", "apks", "xapk", "apkm") -> FileCategory.APPS
            ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv") -> FileCategory.DOCUMENTS
            else -> FileCategory.OTHER
        }
    }
}
