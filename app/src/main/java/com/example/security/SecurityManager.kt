package com.example.security

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

data class TransferSessionAuth(
    val sessionId: String,
    val token: String,
    val pairingCode: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + SESSION_TTL_MS,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs > expiresAtMs

    companion object {
        const val SESSION_TTL_MS: Long = 30L * 60L * 1000L // 30 minutes
    }
}

object SecurityManager {
    private val secureRandom = SecureRandom()
    private const val TOKEN_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun createSessionAuth(): TransferSessionAuth {
        return TransferSessionAuth(
            sessionId = generateRandomHex(8),
            token = generateRandomToken(16),
            pairingCode = generatePairingCode(),
        )
    }

    fun generateRandomToken(length: Int = 16): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(TOKEN_CHARS[secureRandom.nextInt(TOKEN_CHARS.length)])
        }
        return sb.toString()
    }

    fun generateRandomHex(byteCount: Int = 8): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    fun generatePairingCode(): String {
        val value = 100000 + secureRandom.nextInt(900000)
        return value.toString()
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    /**
     * Streams file content through SHA-256 without loading the entire file into RAM.
     */
    fun computeSha256(file: File, bufferSize: Int = 64 * 1024): String {
        FileInputStream(file).use { input ->
            return computeSha256(input, bufferSize)
        }
    }

    fun computeSha256(input: InputStream, bufferSize: Int = 64 * 1024): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(bufferSize)
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    /**
     * Prevents path traversal attacks (e.g. "../../system") and strips invalid filesystem chars.
     */
    fun sanitizeRelativePath(rawPath: String): String {
        val normalized = rawPath.replace('\\', '/').trim('/')
        val segments = normalized.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .map { seg -> seg.replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_") }
        return if (segments.isEmpty()) "received_file" else segments.joinToString("/")
    }

    fun sanitizeFileName(rawName: String): String {
        val clean = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_")
            .trim()
        return clean.ifBlank { "file_${System.currentTimeMillis()}" }
    }

    /**
     * Resolves a unique file path inside [rootDir] without overwriting existing files.
     */
    fun resolveUniqueFile(rootDir: File, relativePath: String): File {
        val safeRelative = sanitizeRelativePath(relativePath)
        val candidate = File(rootDir, safeRelative)
        val canonicalRoot = rootDir.canonicalPath
        val canonicalCandidate = candidate.canonicalPath
        require(canonicalCandidate.startsWith(canonicalRoot + File.separator) || canonicalCandidate == canonicalRoot) {
            "Unsafe target path rejected"
        }
        candidate.parentFile?.mkdirs()
        if (!candidate.exists()) return candidate

        val parent = candidate.parentFile ?: rootDir
        val fileName = candidate.name
        val dotIndex = fileName.lastIndexOf('.')
        val base = if (dotIndex > 0) fileName.substring(0, dotIndex) else fileName
        val ext = if (dotIndex > 0) fileName.substring(dotIndex) else ""

        var index = 1
        while (true) {
            val next = File(parent, "$base ($index)$ext")
            if (!next.exists()) return next
            index++
        }
    }
}
