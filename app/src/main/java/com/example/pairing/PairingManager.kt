package com.example.pairing

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.ConnectionMethod
import com.example.core.PairingPayload
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLDecoder
import java.net.URLEncoder

object PairingManager {
    private const val PREFIX = "ZYZ1"

    /**
     * Encodes non-sensitive ephemeral pairing metadata into a compact QR payload string.
     * Never stores permanent credentials or personal information.
     */
    fun encodePayload(payload: PairingPayload): String {
        val encName = URLEncoder.encode(payload.deviceName.take(32), "UTF-8")
        return listOf(
            PREFIX,
            payload.host,
            payload.port.toString(),
            payload.sessionId,
            payload.token,
            payload.method.name,
            encName,
            payload.pairingCode,
        ).joinToString("|")
    }

    fun decodePayload(raw: String): PairingPayload? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("$PREFIX|")) return null
        val parts = trimmed.split("|")
        if (parts.size < 6) return null
        val host = parts[1].trim()
        val port = parts[2].toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        val sessionId = parts[3].trim()
        val token = parts[4].trim()
        if (sessionId.isEmpty() || token.isEmpty()) return null
        val method = runCatching { ConnectionMethod.valueOf(parts[5].trim()) }
            .getOrDefault(ConnectionMethod.LOCAL_WIFI)
        val deviceName = if (parts.size >= 7) {
            runCatching { URLDecoder.decode(parts[6], "UTF-8") }.getOrDefault("")
        } else ""
        val code = if (parts.size >= 8) parts[7].trim() else ""

        return PairingPayload(
            version = 1,
            host = host,
            port = port,
            sessionId = sessionId,
            token = token,
            method = method,
            deviceName = deviceName,
            pairingCode = code,
        )
    }

    fun validateManualInput(ip: String, portText: String, code: String): Result<Triple<String, Int, String>> {
        val cleanIp = ip.trim()
        if (!isValidIpv4OrHost(cleanIp)) {
            return Result.failure(IllegalArgumentException("Enter a valid local IP address (for example 192.168.43.1)."))
        }
        val port = portText.trim().toIntOrNull()
        if (port == null || port !in 1024..65535) {
            return Result.failure(IllegalArgumentException("Enter a valid port between 1024 and 65535."))
        }
        val cleanCode = code.trim()
        if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("Enter the 6-digit pairing code shown on the receiver."))
        }
        return Result.success(Triple(cleanIp, port, cleanCode))
    }

    fun isValidIpv4OrHost(host: String): Boolean {
        val ipv4Regex = Regex("^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$")
        return ipv4Regex.matches(host)
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        }.getOrNull()
    }
}
