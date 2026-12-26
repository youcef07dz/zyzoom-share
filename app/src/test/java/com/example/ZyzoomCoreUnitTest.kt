package com.example

import com.example.core.ConnectionMethod
import com.example.core.FormatUtils
import com.example.core.PairingPayload
import com.example.pairing.PairingManager
import com.example.security.SecurityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ZyzoomCoreUnitTest {

    @Test
    fun pairingPayloadRoundTrip() {
        val original = PairingPayload(
            version = 1,
            host = "192.168.43.1",
            port = 49880,
            sessionId = "abcd1234",
            token = "SECRETKEY9876543",
            method = ConnectionMethod.HOTSPOT,
            deviceName = "Pixel 9",
            pairingCode = "482910",
        )
        val encoded = PairingManager.encodePayload(original)
        val decoded = PairingManager.decodePayload(encoded)
        assertNotNull(decoded)
        assertEquals(original.host, decoded?.host)
        assertEquals(original.port, decoded?.port)
        assertEquals(original.sessionId, decoded?.sessionId)
        assertEquals(original.token, decoded?.token)
        assertEquals(original.method, decoded?.method)
        assertEquals(original.deviceName, decoded?.deviceName)
        assertEquals(original.pairingCode, decoded?.pairingCode)
    }

    @Test
    fun manualPairingValidation() {
        assertTrue(PairingManager.validateManualInput("192.168.1.24", "49880", "123456").isSuccess)
        assertFalse(PairingManager.validateManualInput("999.1.1.1", "49880", "123456").isSuccess)
        assertFalse(PairingManager.validateManualInput("192.168.1.24", "80", "123456").isSuccess)
        assertFalse(PairingManager.validateManualInput("192.168.1.24", "49880", "12a").isSuccess)
    }

    @Test
    fun pathTraversalIsSanitized() {
        val cleaned = SecurityManager.sanitizeRelativePath("../../etc/passwd")
        assertEquals("etc/passwd", cleaned)
        assertFalse(cleaned.contains(".."))
    }

    @Test
    fun streamingSha256IsDeterministic() {
        val hash1 = SecurityManager.computeSha256(ByteArrayInputStream("zyzoom-share".toByteArray()))
        val hash2 = SecurityManager.computeSha256(ByteArrayInputStream("zyzoom-share".toByteArray()))
        assertEquals(hash1, hash2)
        assertEquals(64, hash1.length)
    }

    @Test
    fun formatUtilsWorkCorrectly() {
        assertEquals("0 B", FormatUtils.formatBytes(0))
        assertEquals("1.0 KB", FormatUtils.formatBytes(1024))
        assertEquals("1.0 MB", FormatUtils.formatBytes(1024 * 1024))
        assertEquals("1m 05s", FormatUtils.formatEta(65))
    }
}
