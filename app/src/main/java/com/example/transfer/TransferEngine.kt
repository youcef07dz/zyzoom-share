package com.example.transfer

import android.content.Context
import com.example.core.ConnectionMethod
import com.example.core.FileTransferProgress
import com.example.core.IncomingTransferRequest
import com.example.core.ReceivedAppBundle
import com.example.core.TransferDirection
import com.example.core.TransferItem
import com.example.core.TransferSessionState
import com.example.core.TransferStatus
import com.example.networking.NetworkUtils
import com.example.security.SecurityManager
import com.example.security.TransferSessionAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * High-speed buffered TCP transfer engine:
 * - Zero full-file RAM loading (64 KB – 256 KB configurable streaming buffers)
 * - Ephemeral session/token/pairing-code authentication
 * - Explicit receiver approval before streaming bytes
 * - Pause, resume (byte-offset checkpoints), cancel, automatic reconnect retry
 * - Duplicate filename safety & SHA-256 end-to-end integrity verification
 * - Grouped APK / split APK / OBB tracking on receive completion
 */
class TransferEngine(
    private val context: Context,
    private val receivedRootDir: File,
    var bufferSizeBytes: Int = 128 * 1024,
) {
    private val appContext = context.applicationContext
    private val isPaused = AtomicBoolean(false)
    private val isCancelled = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var activeClientSocket: Socket? = null
    private var approvalDeferred: CompletableDeferred<Boolean>? = null

    private val _sessionState = MutableStateFlow(TransferSessionState())
    val sessionState: StateFlow<TransferSessionState> = _sessionState.asStateFlow()

    private val _incomingRequest = MutableStateFlow<IncomingTransferRequest?>(null)
    val incomingRequest: StateFlow<IncomingTransferRequest?> = _incomingRequest.asStateFlow()

    @Volatile
    var currentAuth: TransferSessionAuth? = null
        private set

    fun startReceivingServer(
        scope: CoroutineScope,
        port: Int = NetworkUtils.DEFAULT_TRANSFER_PORT,
        deviceName: String,
        method: ConnectionMethod,
        onFileReceived: (File, Boolean, String?) -> Unit,
    ): TransferSessionAuth {
        stopReceivingServer()
        val auth = SecurityManager.createSessionAuth()
        currentAuth = auth
        isPaused.set(false)
        isCancelled.set(false)

        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = ss
                while (isActive && !auth.isExpired()) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    handleIncomingClient(client, auth, method, onFileReceived)
                }
            } catch (e: Exception) {
                if (e !is CancellationException && isActive) {
                    _sessionState.value = _sessionState.value.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = "Receiver server error: ${e.message}",
                    )
                }
            } finally {
                runCatching { serverSocket?.close() }
                serverSocket = null
            }
        }
        return auth
    }

    fun respondToIncomingRequest(accept: Boolean) {
        approvalDeferred?.complete(accept)
        _incomingRequest.value = null
    }

    fun pause() {
        isPaused.set(true)
        if (_sessionState.value.status == TransferStatus.TRANSFERRING) {
            _sessionState.value = _sessionState.value.copy(status = TransferStatus.PAUSED, currentSpeedBytesPerSec = 0L)
        }
    }

    fun resume() {
        isPaused.set(false)
        if (_sessionState.value.status == TransferStatus.PAUSED) {
            _sessionState.value = _sessionState.value.copy(status = TransferStatus.TRANSFERRING)
        }
    }

    fun cancelActiveTransfer() {
        isCancelled.set(true)
        isPaused.set(false)
        approvalDeferred?.complete(false)
        _incomingRequest.value = null
        runCatching { activeClientSocket?.close() }
        activeClientSocket = null
        _sessionState.value = _sessionState.value.copy(status = TransferStatus.CANCELLED, currentSpeedBytesPerSec = 0L)
    }

    fun stopReceivingServer() {
        serverJob?.cancel()
        serverJob = null
        approvalDeferred?.complete(false)
        _incomingRequest.value = null
        runCatching { activeClientSocket?.close() }
        activeClientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        currentAuth = null
    }

    fun resetState() {
        _sessionState.value = TransferSessionState()
    }

    suspend fun sendFiles(
        host: String,
        port: Int,
        sessionId: String,
        authSecret: String,
        isPairingCodeAuth: Boolean,
        senderName: String,
        peerName: String,
        method: ConnectionMethod,
        items: List<TransferItem>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Select at least one file to send."))
        }
        isPaused.set(false)
        isCancelled.set(false)

        val totalBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val progressList = items.map {
            FileTransferProgress(
                itemId = it.id,
                name = it.name,
                relativePath = it.relativePath,
                bytesTransferred = 0L,
                totalBytes = it.sizeBytes,
                speedBytesPerSec = 0L,
                avgSpeedBytesPerSec = 0L,
                status = TransferStatus.CONNECTING,
                packageName = it.packageName,
                isSplitApkComponent = it.isSplitApkComponent,
                isObbFile = it.isObbFile,
            )
        }.toMutableList()

        _sessionState.value = TransferSessionState(
            direction = TransferDirection.SENDING,
            status = TransferStatus.CONNECTING,
            peerName = peerName.ifBlank { host },
            method = method,
            files = progressList.toList(),
            totalBytes = totalBytes,
        )

        var attempt = 0
        val maxAttempts = 2
        var lastError: Exception? = null

        while (attempt < maxAttempts && !isCancelled.get()) {
            attempt++
            var socket: Socket? = null
            try {
                socket = Socket().apply {
                    tcpNoDelay = true
                    sendBufferSize = bufferSizeBytes
                    receiveBufferSize = bufferSizeBytes
                    connect(InetSocketAddress(host, port), 8000)
                    soTimeout = 60_000
                }
                activeClientSocket = socket

                val out = DataOutputStream(BufferedOutputStream(socket.outputStream, bufferSizeBytes))
                val inp = DataInputStream(BufferedInputStream(socket.inputStream, bufferSizeBytes))

                // 1. Handshake
                out.writeUTF(PROTOCOL_MAGIC)
                out.writeInt(PROTOCOL_VERSION)
                out.writeUTF(if (isPairingCodeAuth) AUTH_MODE_CODE else AUTH_MODE_TOKEN)
                out.writeUTF(sessionId)
                out.writeUTF(authSecret)
                out.writeUTF(senderName.take(40))
                out.writeInt(items.size)
                out.writeLong(totalBytes)
                for (item in items) {
                    out.writeUTF(item.id)
                    out.writeUTF(item.name)
                    out.writeUTF(SecurityManager.sanitizeRelativePath(item.relativePath))
                    out.writeLong(item.sizeBytes)
                    out.writeUTF(item.mimeType)
                    out.writeUTF(item.packageName.orEmpty())
                    out.writeBoolean(item.isSplitApkComponent)
                    out.writeBoolean(item.isObbFile)
                    out.writeUTF(item.groupDisplayName.orEmpty())
                }
                out.flush()

                _sessionState.value = _sessionState.value.copy(status = TransferStatus.AWAITING_APPROVAL)

                // 2. Auth + Receiver Approval response
                val approved = inp.readBoolean()
                val responseMsg = inp.readUTF()
                if (!approved) {
                    val err = IllegalStateException(responseMsg.ifBlank { "Receiver declined the transfer." })
                    _sessionState.value = _sessionState.value.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = err.message,
                    )
                    return@withContext Result.failure(err)
                }

                // 3. Stream each file with resume offset negotiation & SHA-256 integrity
                val sessionStartMs = System.currentTimeMillis()
                var cumulativeSent = 0L
                val buffer = ByteArray(bufferSizeBytes)

                _sessionState.value = _sessionState.value.copy(status = TransferStatus.TRANSFERRING)

                for (index in items.indices) {
                    if (isCancelled.get()) break
                    val item = items[index]

                    // Receiver reports resume byte offset (0 if fresh)
                    val resumeOffset = inp.readLong().coerceIn(0L, item.sizeBytes)
                    var fileSent = resumeOffset
                    val fileStartMs = System.currentTimeMillis()
                    var lastSampleMs = fileStartMs
                    var lastSampleBytes = fileSent
                    var currentSpeed = 0L

                    val digest = MessageDigest.getInstance("SHA-256")

                    openItemStream(item)?.use { rawIn ->
                        // Hash skipped bytes so final SHA-256 always matches whole file
                        if (resumeOffset > 0L) {
                            var skipped = 0L
                            while (skipped < resumeOffset) {
                                val toRead = minOf(buffer.size.toLong(), resumeOffset - skipped).toInt()
                                val r = rawIn.read(buffer, 0, toRead)
                                if (r == -1) break
                                digest.update(buffer, 0, r)
                                skipped += r
                            }
                        }

                        var bytesRead: Int
                        while (true) {
                            while (isPaused.get() && !isCancelled.get()) {
                                delay(120L)
                            }
                            if (isCancelled.get()) break

                            bytesRead = rawIn.read(buffer)
                            if (bytesRead == -1) break

                            out.write(buffer, 0, bytesRead)
                            digest.update(buffer, 0, bytesRead)
                            fileSent += bytesRead

                            val now = System.currentTimeMillis()
                            val dt = now - lastSampleMs
                            if (dt >= 250L || fileSent >= item.sizeBytes) {
                                currentSpeed = if (dt > 0L) ((fileSent - lastSampleBytes) * 1000L) / dt else currentSpeed
                                lastSampleMs = now
                                lastSampleBytes = fileSent
                                val totalNow = cumulativeSent + fileSent
                                val elapsedSession = (now - sessionStartMs).coerceAtLeast(1L)
                                val avgSpeed = (totalNow * 1000L) / elapsedSession
                                val remaining = (totalBytes - totalNow).coerceAtLeast(0L)
                                val eta = if (avgSpeed > 0L) remaining / avgSpeed else -1L

                                progressList[index] = progressList[index].copy(
                                    bytesTransferred = fileSent,
                                    speedBytesPerSec = currentSpeed,
                                    avgSpeedBytesPerSec = avgSpeed,
                                    status = TransferStatus.TRANSFERRING,
                                )
                                _sessionState.value = _sessionState.value.copy(
                                    status = if (isPaused.get()) TransferStatus.PAUSED else TransferStatus.TRANSFERRING,
                                    currentFileName = item.name,
                                    files = progressList.toList(),
                                    totalBytesTransferred = totalNow,
                                    currentSpeedBytesPerSec = currentSpeed,
                                    averageSpeedBytesPerSec = avgSpeed,
                                    etaSeconds = eta,
                                )
                            }
                        }
                    } ?: throw IllegalStateException("Cannot open source file: ${item.name}")

                    out.flush()
                    if (isCancelled.get()) break

                    val expectedHash = digest.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
                    out.writeUTF(expectedHash)
                    out.flush()

                    val verified = inp.readBoolean()
                    cumulativeSent += fileSent
                    progressList[index] = progressList[index].copy(
                        bytesTransferred = item.sizeBytes,
                        status = if (verified) TransferStatus.COMPLETED else TransferStatus.FAILED,
                        sha256Verified = verified,
                        errorMessage = if (!verified) "SHA-256 verification failed" else null,
                    )
                    _sessionState.value = _sessionState.value.copy(
                        files = progressList.toList(),
                        totalBytesTransferred = cumulativeSent,
                    )
                }

                if (isCancelled.get()) {
                    return@withContext Result.failure(CancellationException("Transfer cancelled."))
                }

                _sessionState.value = _sessionState.value.copy(
                    status = TransferStatus.COMPLETED,
                    currentSpeedBytesPerSec = 0L,
                    etaSeconds = 0L,
                )
                return@withContext Result.success(Unit)
            } catch (e: Exception) {
                lastError = e
                if (isCancelled.get()) break
                if (attempt < maxAttempts) {
                    delay(900L)
                }
            } finally {
                runCatching { socket?.close() }
                activeClientSocket = null
            }
        }

        val err = lastError ?: IllegalStateException("Transfer failed.")
        _sessionState.value = _sessionState.value.copy(
            status = TransferStatus.FAILED,
            errorMessage = err.message ?: "Connection lost. Check Wi-Fi or Hotspot and retry.",
            currentSpeedBytesPerSec = 0L,
        )
        Result.failure(err)
    }

    private suspend fun handleIncomingClient(
        socket: Socket,
        auth: TransferSessionAuth,
        method: ConnectionMethod,
        onFileReceived: (File, Boolean, String?) -> Unit,
    ) {
        activeClientSocket = socket
        try {
            socket.tcpNoDelay = true
            socket.receiveBufferSize = bufferSizeBytes
            socket.soTimeout = 60_000
            val inp = DataInputStream(BufferedInputStream(socket.inputStream, bufferSizeBytes))
            val out = DataOutputStream(BufferedOutputStream(socket.outputStream, bufferSizeBytes))

            val magic = inp.readUTF()
            val version = inp.readInt()
            if (magic != PROTOCOL_MAGIC || version != PROTOCOL_VERSION) {
                out.writeBoolean(false)
                out.writeUTF("Incompatible protocol version.")
                out.flush()
                return
            }

            val authMode = inp.readUTF()
            val incomingSessionId = inp.readUTF()
            val secret = inp.readUTF()
            val senderName = inp.readUTF().ifBlank { "Nearby Device" }
            val fileCount = inp.readInt().coerceIn(0, 5000)
            val totalBytes = inp.readLong().coerceAtLeast(0L)

            val validAuth = when {
                auth.isExpired() -> false
                authMode == AUTH_MODE_CODE -> SecurityManager.constantTimeEquals(auth.pairingCode, secret)
                authMode == AUTH_MODE_TOKEN -> {
                    SecurityManager.constantTimeEquals(auth.sessionId, incomingSessionId) &&
                        SecurityManager.constantTimeEquals(auth.token, secret)
                }
                else -> false
            }

            if (!validAuth) {
                out.writeBoolean(false)
                out.writeUTF(if (auth.isExpired()) "Session expired. Generate a new QR code." else "Invalid pairing code or token.")
                out.flush()
                return
            }

            val items = ArrayList<TransferItem>(fileCount)
            repeat(fileCount) {
                val id = inp.readUTF()
                val name = SecurityManager.sanitizeFileName(inp.readUTF())
                val relPath = SecurityManager.sanitizeRelativePath(inp.readUTF())
                val size = inp.readLong().coerceAtLeast(0L)
                val mime = inp.readUTF()
                val pkgName = inp.readUTF().ifBlank { null }
                val isSplit = inp.readBoolean()
                val isObb = inp.readBoolean()
                val groupName = inp.readUTF().ifBlank { null }
                items += TransferItem(
                    id = id,
                    name = name,
                    relativePath = relPath,
                    sizeBytes = size,
                    mimeType = mime,
                    packageName = pkgName,
                    isSplitApkComponent = isSplit,
                    isObbFile = isObb,
                    groupDisplayName = groupName,
                )
            }

            val deferred = CompletableDeferred<Boolean>()
            approvalDeferred = deferred
            _incomingRequest.value = IncomingTransferRequest(
                sessionId = incomingSessionId,
                senderName = senderName,
                method = method,
                items = items,
                totalBytes = totalBytes,
            )

            val accepted = deferred.await()
            if (!accepted) {
                out.writeBoolean(false)
                out.writeUTF("Transfer rejected by receiver.")
                out.flush()
                return
            }

            out.writeBoolean(true)
            out.writeUTF("Accepted")
            out.flush()

            val progressList = items.map {
                FileTransferProgress(
                    itemId = it.id,
                    name = it.name,
                    relativePath = it.relativePath,
                    bytesTransferred = 0L,
                    totalBytes = it.sizeBytes,
                    speedBytesPerSec = 0L,
                    avgSpeedBytesPerSec = 0L,
                    status = TransferStatus.TRANSFERRING,
                    packageName = it.packageName,
                    isSplitApkComponent = it.isSplitApkComponent,
                    isObbFile = it.isObbFile,
                )
            }.toMutableList()

            isPaused.set(false)
            isCancelled.set(false)
            _sessionState.value = TransferSessionState(
                direction = TransferDirection.RECEIVING,
                status = TransferStatus.TRANSFERRING,
                peerName = senderName,
                method = method,
                files = progressList.toList(),
                totalBytes = totalBytes,
            )

            val buffer = ByteArray(bufferSizeBytes)
            val sessionStartMs = System.currentTimeMillis()
            var cumulativeReceived = 0L
            val pkgApkMap = linkedMapOf<String, MutableList<String>>()
            val pkgObbMap = linkedMapOf<String, MutableList<String>>()
            val pkgNameMap = linkedMapOf<String, String>()
            val pkgSplitFlag = linkedMapOf<String, Boolean>()

            for (index in items.indices) {
                if (isCancelled.get()) break
                val item = items[index]
                val safeRel = SecurityManager.sanitizeRelativePath(item.relativePath)
                val partFile = File(receivedRootDir, "$safeRel.part")
                partFile.parentFile?.mkdirs()

                val existingOffset = if (partFile.exists() && partFile.length() < item.sizeBytes) {
                    partFile.length()
                } else {
                    if (partFile.exists()) partFile.delete()
                    0L
                }

                out.writeLong(existingOffset)
                out.flush()

                var received = existingOffset
                var lastSampleMs = System.currentTimeMillis()
                var lastSampleBytes = received
                var currentSpeed = 0L

                RandomAccessFile(partFile, "rw").use { raf ->
                    raf.seek(existingOffset)
                    while (received < item.sizeBytes && !isCancelled.get()) {
                        while (isPaused.get() && !isCancelled.get()) {
                            delay(120L)
                        }
                        val toRead = minOf(buffer.size.toLong(), item.sizeBytes - received).toInt()
                        val read = inp.read(buffer, 0, toRead)
                        if (read == -1) throw IllegalStateException("Stream interrupted while receiving ${item.name}.")
                        raf.write(buffer, 0, read)
                        received += read

                        val now = System.currentTimeMillis()
                        val dt = now - lastSampleMs
                        if (dt >= 250L || received >= item.sizeBytes) {
                            currentSpeed = if (dt > 0L) ((received - lastSampleBytes) * 1000L) / dt else currentSpeed
                            lastSampleMs = now
                            lastSampleBytes = received
                            val totalNow = cumulativeReceived + received
                            val elapsed = (now - sessionStartMs).coerceAtLeast(1L)
                            val avgSpeed = (totalNow * 1000L) / elapsed
                            val remaining = (totalBytes - totalNow).coerceAtLeast(0L)
                            val eta = if (avgSpeed > 0L) remaining / avgSpeed else -1L

                            progressList[index] = progressList[index].copy(
                                bytesTransferred = received,
                                speedBytesPerSec = currentSpeed,
                                avgSpeedBytesPerSec = avgSpeed,
                            )
                            _sessionState.value = _sessionState.value.copy(
                                status = if (isPaused.get()) TransferStatus.PAUSED else TransferStatus.TRANSFERRING,
                                currentFileName = item.name,
                                files = progressList.toList(),
                                totalBytesTransferred = totalNow,
                                currentSpeedBytesPerSec = currentSpeed,
                                averageSpeedBytesPerSec = avgSpeed,
                                etaSeconds = eta,
                            )
                        }
                    }
                }

                if (isCancelled.get()) break

                val expectedHash = inp.readUTF()
                _sessionState.value = _sessionState.value.copy(status = TransferStatus.VERIFYING)
                val actualHash = SecurityManager.computeSha256(partFile, bufferSizeBytes)
                val verified = expectedHash.equals(actualHash, ignoreCase = true)

                val finalFile = SecurityManager.resolveUniqueFile(receivedRootDir, safeRel)
                if (!partFile.renameTo(finalFile)) {
                    FileInputStream(partFile).use { input ->
                        FileOutputStream(finalFile).use { output -> input.copyTo(output, bufferSizeBytes) }
                    }
                    partFile.delete()
                }

                out.writeBoolean(verified)
                out.flush()

                item.packageName?.let { pkg ->
                    pkgNameMap[pkg] = item.groupDisplayName ?: pkg
                    if (item.isObbFile || finalFile.extension.equals("obb", ignoreCase = true)) {
                        pkgObbMap.getOrPut(pkg) { mutableListOf() }.add(finalFile.absolutePath)
                    } else if (finalFile.extension.equals("apk", ignoreCase = true)) {
                        pkgApkMap.getOrPut(pkg) { mutableListOf() }.add(finalFile.absolutePath)
                        if (item.isSplitApkComponent) pkgSplitFlag[pkg] = true
                    }
                }

                onFileReceived(finalFile, verified, item.packageName)

                cumulativeReceived += received
                progressList[index] = progressList[index].copy(
                    bytesTransferred = item.sizeBytes,
                    status = if (verified) TransferStatus.COMPLETED else TransferStatus.FAILED,
                    sha256Verified = verified,
                    localOutputPath = finalFile.absolutePath,
                    errorMessage = if (!verified) "Integrity check mismatch" else null,
                )
            }

            if (!isCancelled.get()) {
                val bundles = pkgApkMap.map { (pkg, apks) ->
                    ReceivedAppBundle(
                        packageName = pkg,
                        displayName = pkgNameMap[pkg] ?: pkg,
                        apkPaths = apks,
                        obbPaths = pkgObbMap[pkg].orEmpty(),
                        isSplit = pkgSplitFlag[pkg] == true || apks.size > 1,
                    )
                }
                _sessionState.value = _sessionState.value.copy(
                    status = TransferStatus.COMPLETED,
                    files = progressList.toList(),
                    totalBytesTransferred = cumulativeReceived,
                    currentSpeedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    completedPackageBundles = bundles,
                )
            }
        } catch (e: Exception) {
            if (!isCancelled.get()) {
                _sessionState.value = _sessionState.value.copy(
                    status = TransferStatus.FAILED,
                    errorMessage = e.message ?: "Receive connection interrupted.",
                    currentSpeedBytesPerSec = 0L,
                )
            }
        } finally {
            _incomingRequest.value = null
            runCatching { socket.close() }
            activeClientSocket = null
        }
    }

    private fun openItemStream(item: TransferItem) = when {
        item.uri != null -> appContext.contentResolver.openInputStream(item.uri)
        item.localPath != null -> File(item.localPath).takeIf { it.exists() }?.let { FileInputStream(it) }
        else -> null
    }

    companion object {
        private const val PROTOCOL_MAGIC = "ZYZOOM_TCP"
        private const val PROTOCOL_VERSION = 1
        private const val AUTH_MODE_TOKEN = "TOKEN"
        private const val AUTH_MODE_CODE = "CODE"
    }
}
