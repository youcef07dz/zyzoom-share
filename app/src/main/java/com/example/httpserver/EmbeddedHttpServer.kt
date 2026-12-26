package com.example.httpserver

import android.content.Context
import com.example.core.FormatUtils
import com.example.core.TransferItem
import com.example.networking.NetworkUtils
import com.example.security.SecurityManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class HttpHostStatus(
    val isRunning: Boolean = false,
    val url: String = "",
    val ipAddress: String = "",
    val port: Int = NetworkUtils.DEFAULT_HTTP_PORT,
    val accessToken: String = "",
    val activeTransferLabel: String = "",
    val activeProgress: Float = 0f,
    val uploadedCount: Int = 0,
    val errorMessage: String? = null,
)

/**
 * Lightweight zero-dependency embedded HTTP/1.1 file transfer server.
 * Features:
 * - Token-authenticated browser UI (no unauthenticated uploads or downloads)
 * - HTTP Range requests for resumable large-file downloads
 * - Streaming upload directly to disk (low RAM usage)
 * - Folder / All-files streaming ZIP download
 * - Live transfer progress reporting to the Android UI
 */
class EmbeddedHttpServer(
    private val context: Context,
    private val receivedRootDir: File,
) {
    private val appContext = context.applicationContext
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var sharedItems: List<TransferItem> = emptyList()
    private var token: String = ""
    private var onUploadComplete: ((File) -> Unit)? = null

    private val _status = MutableStateFlow(HttpHostStatus())
    val status: StateFlow<HttpHostStatus> = _status.asStateFlow()

    fun updateSharedItems(items: List<TransferItem>) {
        sharedItems = items.toList()
    }

    fun start(
        scope: CoroutineScope,
        port: Int = NetworkUtils.DEFAULT_HTTP_PORT,
        onUploaded: (File) -> Unit,
    ) {
        stop()
        onUploadComplete = onUploaded
        token = SecurityManager.generateRandomToken(12)
        val ip = NetworkUtils.getBestLocalIpAddress() ?: "127.0.0.1"

        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = ss
                val url = "http://$ip:$port/?t=$token"
                _status.value = HttpHostStatus(
                    isRunning = true,
                    url = url,
                    ipAddress = ip,
                    port = port,
                    accessToken = token,
                )
                while (isActive) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch(Dispatchers.IO) {
                        handleConnection(client)
                    }
                }
            } catch (e: Exception) {
                _status.value = HttpHostStatus(
                    isRunning = false,
                    errorMessage = "Could not start HTTP server on port $port: ${e.message}",
                )
            } finally {
                runCatching { serverSocket?.close() }
                serverSocket = null
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _status.value = HttpHostStatus(isRunning = false)
    }

    private fun handleConnection(socket: Socket) {
        try {
            socket.soTimeout = 60_000
            val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
            val output = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            val path = rawTarget.substringBefore('?')
            val query = parseQueryParams(rawTarget.substringAfter('?', ""))
            val providedToken = query["t"] ?: headers["x-zyzoom-token"] ?: ""

            if (!SecurityManager.constantTimeEquals(token, providedToken)) {
                sendText(output, "401 Unauthorized", "text/plain", "Valid session token required. Scan the QR code on the Android device.")
                return
            }

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    sendHtml(output, buildWebPortalHtml())
                }
                method == "GET" && path == "/download-all.zip" -> {
                    sendZipBundle(output)
                }
                method == "GET" && path.startsWith("/download/") -> {
                    val idx = path.removePrefix("/download/").toIntOrNull()
                    val item = idx?.let { sharedItems.getOrNull(it) }
                    if (item == null) {
                        sendText(output, "404 Not Found", "text/plain", "File not found")
                    } else {
                        sendItemWithRange(output, item, headers["range"])
                    }
                }
                method == "POST" && path == "/upload" -> {
                    handleStreamUpload(input, output, headers, query)
                }
                else -> {
                    sendText(output, "404 Not Found", "text/plain", "Not found")
                }
            }
        } catch (_: Exception) {
            // Client disconnected
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun handleStreamUpload(
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>,
        query: Map<String, String>,
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
        val rawName = query["name"] ?: headers["x-file-name"] ?: "upload_${System.currentTimeMillis()}"
        val safeName = SecurityManager.sanitizeFileName(URLDecoder.decode(rawName, "UTF-8"))
        val uploadDir = File(receivedRootDir, "BrowserUploads").apply { mkdirs() }
        val targetFile = SecurityManager.resolveUniqueFile(uploadDir, safeName)

        if (contentLength <= 0L) {
            sendText(output, "400 Bad Request", "text/plain", "Empty upload or missing Content-Length.")
            return
        }

        _status.value = _status.value.copy(activeTransferLabel = "Receiving $safeName", activeProgress = 0f)
        val buffer = ByteArray(64 * 1024)
        var received = 0L
        FileOutputStream(targetFile).use { fos ->
            while (received < contentLength) {
                val toRead = minOf(buffer.size.toLong(), contentLength - received).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read == -1) break
                fos.write(buffer, 0, read)
                received += read
                val progress = (received.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                _status.value = _status.value.copy(activeProgress = progress)
            }
        }
        onUploadComplete?.invoke(targetFile)
        _status.value = _status.value.copy(
            activeTransferLabel = "Received $safeName",
            activeProgress = 1f,
            uploadedCount = _status.value.uploadedCount + 1,
        )
        sendText(output, "200 OK", "application/json", """{"ok":true,"file":"${escapeJson(targetFile.name)}"}""")
    }

    private fun sendItemWithRange(output: OutputStream, item: TransferItem, rangeHeader: String?) {
        val totalSize = item.sizeBytes.coerceAtLeast(0L)
        var start = 0L
        var end = (totalSize - 1L).coerceAtLeast(0L)
        var isPartial = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && totalSize > 0L) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(',')
            val s = rangeSpec.substringBefore('-').trim()
            val e = rangeSpec.substringAfter('-', "").trim()
            s.toLongOrNull()?.let { start = it.coerceIn(0L, totalSize - 1L) }
            e.toLongOrNull()?.let { end = it.coerceIn(start, totalSize - 1L) }
            isPartial = true
        }

        val length = if (totalSize > 0L) (end - start + 1L) else 0L
        val safeDownloadName = SecurityManager.sanitizeFileName(item.name)
        val encodedName = URLEncoder.encode(safeDownloadName, "UTF-8").replace("+", "%20")

        val headerSb = StringBuilder()
        headerSb.append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        headerSb.append("Content-Type: ${item.mimeType}\r\n")
        headerSb.append("Accept-Ranges: bytes\r\n")
        if (isPartial) {
            headerSb.append("Content-Range: bytes $start-$end/$totalSize\r\n")
        }
        headerSb.append("Content-Length: $length\r\n")
        headerSb.append("Content-Disposition: attachment; filename=\"$safeDownloadName\"; filename*=UTF-8''$encodedName\r\n")
        headerSb.append("Connection: close\r\n\r\n")
        output.write(headerSb.toString().toByteArray(Charsets.US_ASCII))
        output.flush()

        val stream = openItemStream(item) ?: return
        _status.value = _status.value.copy(activeTransferLabel = "Sending $safeDownloadName", activeProgress = 0f)
        stream.use { input ->
            if (start > 0L) {
                var skipped = 0L
                val skipBuf = ByteArray(32 * 1024)
                while (skipped < start) {
                    val r = input.read(skipBuf, 0, minOf(skipBuf.size.toLong(), start - skipped).toInt())
                    if (r == -1) break
                    skipped += r
                }
            }
            val buffer = ByteArray(64 * 1024)
            var sent = 0L
            while (sent < length) {
                val toRead = minOf(buffer.size.toLong(), length - sent).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read == -1) break
                output.write(buffer, 0, read)
                sent += read
                if (length > 0L) {
                    _status.value = _status.value.copy(
                        activeProgress = (sent.toFloat() / length.toFloat()).coerceIn(0f, 1f),
                    )
                }
            }
        }
        output.flush()
    }

    private fun sendZipBundle(output: OutputStream) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Disposition: attachment; filename=\"zyzoom_share_bundle.zip\"\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        ZipOutputStream(output).use { zip ->
            val usedNames = HashSet<String>()
            val buffer = ByteArray(32 * 1024)
            for (item in sharedItems) {
                var entryPath = SecurityManager.sanitizeRelativePath(item.relativePath)
                if (!usedNames.add(entryPath)) {
                    entryPath = "${System.nanoTime()}_$entryPath"
                }
                val stream = openItemStream(item) ?: continue
                zip.putNextEntry(ZipEntry(entryPath))
                stream.use { inp ->
                    var read: Int
                    while (inp.read(buffer).also { read = it } != -1) {
                        zip.write(buffer, 0, read)
                    }
                }
                zip.closeEntry()
            }
            zip.finish()
        }
        output.flush()
    }

    private fun openItemStream(item: TransferItem): InputStream? = when {
        item.uri != null -> appContext.contentResolver.openInputStream(item.uri)
        item.localPath != null -> File(item.localPath).takeIf { it.exists() }?.let { FileInputStream(it) }
        else -> null
    }

    private fun sendHtml(output: OutputStream, html: String) {
        sendText(output, "200 OK", "text/html; charset=utf-8", html)
    }

    private fun sendText(output: OutputStream, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun buildWebPortalHtml(): String {
        val rows = sharedItems.mapIndexed { idx, item ->
            val safeName = escapeHtml(item.name)
            val safePath = escapeHtml(item.relativePath)
            val sizeText = FormatUtils.formatBytes(item.sizeBytes)
            """<div class="row"><div><div class="name">$safeName</div><div class="meta">$safePath &bull; $sizeText</div></div><a class="btn" href="/download/$idx?t=$token">Download</a></div>"""
        }.joinToString("")

        val listContent = if (rows.isNotBlank()) {
            """<div class="card"><div class="head"><h2>Shared Files (${sharedItems.size})</h2><a class="btn sec" href="/download-all.zip?t=$token">Download ZIP</a></div>$rows</div>"""
        } else {
            """<div class="card"><p class="meta">No files selected on the phone yet. You can still upload files below.</p></div>"""
        }

        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>Zyzoom Share</title>
              <style>
                body{font-family:system-ui,-apple-system,sans-serif;background:#f4f7fc;color:#0b1426;margin:0;padding:24px}
                .wrap{max-width:720px;margin:0 auto}
                h1{margin:0 0 4px;font-size:26px;color:#0a66ff}
                .sub{margin:0 0 20px;color:#4a5872;font-size:14px}
                .card{background:#fff;border-radius:16px;padding:18px;margin-bottom:16px;box-shadow:0 2px 10px rgba(10,20,40,.06)}
                .head{display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;gap:12px}
                h2{margin:0;font-size:17px}
                .row{display:flex;justify-content:space-between;align-items:center;padding:12px 0;border-top:1px solid #e9eff8;gap:12px}
                .name{font-weight:600;word-break:break-all}
                .meta{font-size:12px;color:#4a5872;margin-top:2px}
                .btn{background:#0a66ff;color:#fff;text-decoration:none;padding:10px 16px;border-radius:10px;font-weight:600;font-size:13px;border:none;cursor:pointer;white-space:nowrap}
                .btn.sec{background:#00a878}
                .bar{height:8px;background:#e9eff8;border-radius:99px;overflow:hidden;margin-top:12px}
                .fill{height:100%;width:0%;background:#0a66ff;transition:width .15s}
                #status{font-size:13px;color:#4a5872;margin-top:8px}
              </style>
            </head>
            <body>
              <div class="wrap">
                <h1>Zyzoom Share</h1>
                <p class="sub">Local offline transfer &bull; Resumable downloads &bull; Authenticated session</p>
                $listContent
                <div class="card">
                  <h2>Upload to Phone</h2>
                  <p class="meta">Select one or more files to send directly over local Wi-Fi.</p>
                  <input id="picker" type="file" multiple style="margin:12px 0;width:100%" />
                  <button class="btn" onclick="uploadFiles()">Upload Selected</button>
                  <div class="bar"><div id="fill" class="fill"></div></div>
                  <div id="status">Ready</div>
                </div>
              </div>
              <script>
                const token = "$token";
                async function uploadFiles(){
                  const files = document.getElementById('picker').files;
                  if(!files.length){ document.getElementById('status').textContent='Pick at least one file.'; return; }
                  for(let i=0;i<files.length;i++){
                    const f = files[i];
                    document.getElementById('status').textContent = 'Uploading ' + f.name + ' (' + (i+1) + '/' + files.length + ')';
                    await new Promise((resolve,reject)=>{
                      const xhr = new XMLHttpRequest();
                      xhr.open('POST', '/upload?t=' + encodeURIComponent(token) + '&name=' + encodeURIComponent(f.name));
                      xhr.upload.onprogress = e => { if(e.lengthComputable){ document.getElementById('fill').style.width = Math.round((e.loaded/e.total)*100) + '%'; } };
                      xhr.onload = () => xhr.status===200 ? resolve() : reject(xhr.responseText);
                      xhr.onerror = () => reject('Network error');
                      xhr.send(f);
                    });
                  }
                  document.getElementById('status').textContent = 'All files uploaded to Zyzoom Share!';
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("ISO-8859-1")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("ISO-8859-1")
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escapeJson(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
}
