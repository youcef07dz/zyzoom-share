package com.example.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.example.core.DiscoveredDevice
import com.example.core.ConnectionMethod
import com.example.core.PermissionHelper
import com.example.security.SecurityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * Real Bluetooth RFCOMM fallback transfer engine used when Wi-Fi hardware or LAN is unavailable.
 */
class BluetoothTransferManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = btManager?.adapter
    private var serverSocket: BluetoothServerSocket? = null

    fun isAvailable(): Boolean = adapter != null

    fun isEnabled(): Boolean = try {
        adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<DiscoveredDevice> {
        if (!PermissionHelper.hasBluetoothConnectPermission(appContext)) return emptyList()
        return runCatching {
            adapter?.bondedDevices?.map { dev: BluetoothDevice ->
                DiscoveredDevice(
                    id = "bt_${dev.address}",
                    name = dev.name ?: "Bluetooth Device",
                    host = "",
                    port = 0,
                    method = ConnectionMethod.BLUETOOTH,
                    bluetoothAddress = dev.address,
                )
            } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    suspend fun sendSingleStream(
        address: String,
        fileName: String,
        sizeBytes: Long,
        inputProvider: () -> InputStream?,
        onProgress: (Long) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!PermissionHelper.hasBluetoothConnectPermission(appContext)) {
            return@withContext Result.failure(SecurityException("Bluetooth permission required."))
        }
        val device = adapter?.getRemoteDevice(address)
            ?: return@withContext Result.failure(IllegalStateException("Bluetooth adapter unavailable."))
        var socket: BluetoothSocket? = null
        try {
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
            runCatching { adapter.cancelDiscovery() }
            socket.connect()
            val out = DataOutputStream(socket.outputStream)
            out.writeUTF(SecurityManager.sanitizeFileName(fileName))
            out.writeLong(sizeBytes)
            out.flush()

            val buffer = ByteArray(16 * 1024)
            var totalSent = 0L
            inputProvider()?.use { input ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    out.write(buffer, 0, read)
                    totalSent += read
                    onProgress(totalSent)
                }
            } ?: return@withContext Result.failure(IllegalStateException("Could not open source file."))
            out.flush()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { socket?.close() }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun listenOnceAndReceive(
        outputDir: File,
        onProgress: (String, Long, Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!PermissionHelper.hasBluetoothConnectPermission(appContext)) {
            return@withContext Result.failure(SecurityException("Bluetooth permission required."))
        }
        var socket: BluetoothSocket? = null
        try {
            serverSocket = adapter?.listenUsingRfcommWithServiceRecord("ZyzoomShare", SERVICE_UUID)
            socket = serverSocket?.accept()
                ?: return@withContext Result.failure(IllegalStateException("Bluetooth server socket unavailable."))
            val input = DataInputStream(socket.inputStream)
            val fileName = SecurityManager.sanitizeFileName(input.readUTF())
            val size = input.readLong()
            val outFile = SecurityManager.resolveUniqueFile(outputDir, fileName)
            val buffer = ByteArray(16 * 1024)
            var received = 0L
            FileOutputStream(outFile).use { fos ->
                while (received < size) {
                    val toRead = minOf(buffer.size.toLong(), size - received).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read == -1) break
                    fos.write(buffer, 0, read)
                    received += read
                    onProgress(fileName, received, size)
                }
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { socket?.close() }
            stopServer()
        }
    }

    fun stopServer() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("8e2943a0-91b7-4e21-8b45-4c7352796a01")
    }
}
