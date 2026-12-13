package com.tvhandoff

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class HandoffServer(
    private val port: Int = 8765,
    private val onPlay: (PlayRequest) -> Unit,
    private val onQueue: (QueueRequest) -> Unit = {},
    private val onControl: (String, Long) -> Unit,
    private val onOpenUrl: (String) -> Unit = {}
) {
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        executor.execute {
            try {
                val socket = ServerSocket(port)
                socket.reuseAddress = true
                serverSocket = socket
                PlaybackState.serverRunning = true
                PlaybackState.serverPort = port
                PlaybackState.notifyChanged()

                while (running && !socket.isClosed) {
                    val client = socket.accept()
                    executor.execute { handleClient(client) }
                }
            } catch (_: Exception) {
                PlaybackState.serverRunning = false
                PlaybackState.notifyChanged()
            }
        }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        PlaybackState.serverRunning = false
        PlaybackState.notifyChanged()
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val input = BufferedInputStream(s.getInputStream())
            val output = s.getOutputStream()

            val headerBytes = readUntilHeadersEnd(input) ?: return
            val headerText = String(headerBytes, StandardCharsets.UTF_8)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val requestParts = lines[0].split(" ")
            if (requestParts.size < 2) return
            val method = requestParts[0].uppercase()
            val path = requestParts[1].substringBefore("?")

            var contentLength = 0
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    val key = lines[i].substring(0, idx).trim().lowercase()
                    val value = lines[i].substring(idx + 1).trim()
                    if (key == "content-length") {
                        contentLength = value.toIntOrNull() ?: 0
                    }
                }
            }

            if (method == "OPTIONS") {
                sendResponse(output, 204, "No Content", "")
                return
            }

            val body = if (contentLength > 0 && contentLength < 1024 * 1024) {
                val buf = ByteArray(contentLength)
                var totalRead = 0
                while (totalRead < contentLength) {
                    val read = input.read(buf, totalRead, contentLength - totalRead)
                    if (read == -1) break
                    totalRead += read
                }
                String(buf, 0, totalRead, StandardCharsets.UTF_8)
            } else {
                ""
            }

            when {
                method == "GET" && path == "/status" -> {
                    val ctrl = PlaybackState.activeController
                    val json = JSONObject().apply {
                        put("ok", true)
                        put("app", "TV Handoff")
                        put("version", AppVersion.VERSION)
                        put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                        put("ip", PlaybackState.getLocalIpAddress())
                        put("port", port)
                        put("playing", PlaybackState.isPlaying)
                        put("ended", PlaybackState.playbackEnded)
                        put("title", PlaybackState.currentTitle)
                        put("positionSec", ctrl?.getPositionSec() ?: 0L)
                        put("durationSec", ctrl?.getDurationSec() ?: 0L)
                        put("paused", ctrl?.isPaused() ?: false)
                        put("queueSize", PlaybackState.queueItems.size)
                        put("queueIndex", PlaybackState.queueIndex)
                    }
                    sendResponse(output, 200, "OK", json.toString())
                }

                method == "POST" && path == "/play" -> {
                    try {
                        val req = parsePlayRequest(body)
                        if (req.url.isBlank()) {
                            sendResponse(output, 400, "Bad Request", """{"ok":false,"error":"URL boş olamaz"}""")
                            return
                        }
                        onPlay(req)
                        sendResponse(output, 200, "OK", """{"ok":true}""")
                    } catch (e: Exception) {
                        val err = JSONObject().put("ok", false).put("error", e.message ?: "Geçersiz istek")
                        sendResponse(output, 400, "Bad Request", err.toString())
                    }
                }

                method == "POST" && path == "/queue" -> {
                    try {
                        val req = parseQueueRequest(body)
                        if (req.items.isEmpty()) {
                            sendResponse(output, 400, "Bad Request", """{"ok":false,"error":"Kuyruk boş olamaz"}""")
                            return
                        }
                        onQueue(req)
                        val resp = JSONObject().put("ok", true).put("count", req.items.size)
                        sendResponse(output, 200, "OK", resp.toString())
                    } catch (e: Exception) {
                        val err = JSONObject().put("ok", false).put("error", e.message ?: "Geçersiz kuyruk isteği")
                        sendResponse(output, 400, "Bad Request", err.toString())
                    }
                }

                method == "POST" && path == "/control" -> {
                    try {
                        val json = JSONObject(body.ifBlank { "{}" })
                        val action = json.optString("action", "")
                        val positionSec = json.optLong("positionSec", 0L)
                        onControl(action, positionSec)
                        sendResponse(output, 200, "OK", """{"ok":true}""")
                    } catch (e: Exception) {
                        val err = JSONObject().put("ok", false).put("error", e.message ?: "Hata")
                        sendResponse(output, 400, "Bad Request", err.toString())
                    }
                }

                method == "POST" && path == "/open-url" -> {
                    try {
                        val json = JSONObject(body.ifBlank { "{}" })
                        val url = json.optString("url", "").trim()
                        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                            sendResponse(output, 400, "Bad Request", """{"ok":false,"error":"Geçerli bir http/https linki gerekli"}""")
                            return
                        }
                        onOpenUrl(url)
                        sendResponse(output, 200, "OK", """{"ok":true}""")
                    } catch (e: Exception) {
                        val err = JSONObject().put("ok", false).put("error", e.message ?: "Hata")
                        sendResponse(output, 400, "Bad Request", err.toString())
                    }
                }

                else -> {
                    sendResponse(output, 404, "Not Found", """{"ok":false,"error":"Bulunamadı"}""")
                }
            }
        }
    }

    private fun parsePlayRequest(body: String): PlayRequest {
        return parsePlayRequestFromJson(JSONObject(body))
    }

    private fun parseQueueRequest(body: String): QueueRequest {
        val json = JSONObject(body)
        val arr = json.optJSONArray("items")
        val items = arrayListOf<PlayRequest>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val req = parsePlayRequestFromJson(obj)
                if (req.url.isNotBlank()) {
                    items.add(req)
                }
            }
        }
        val startIndex = json.optInt("startIndex", 0).coerceAtLeast(0)
        val append = json.optBoolean("append", false)
        return QueueRequest(
            items = items,
            startIndex = if (items.isNotEmpty()) startIndex.coerceAtMost(items.size - 1) else 0,
            append = append
        )
    }

    private fun parsePlayRequestFromJson(json: JSONObject): PlayRequest {
        val url = json.optString("url", "").trim()
        val pageUrl = json.optString("pageUrl", "").trim()
        val title = json.optString("title", "Video").trim().ifBlank { "Video" }
        val kind = json.optString("kind", "").trim().uppercase()
        val positionSec = json.optLong("positionSec", 0L).coerceAtLeast(0L)
        val isYouTube = json.optBoolean("isYouTube", false)

        val headersMap = hashMapOf<String, String>()
        val headersObj = json.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = headersObj.optString(k, "")
                if (v.isNotBlank()) headersMap[k] = v
            }
        }

        val subsList = arrayListOf<SubtitleTrack>()
        val subsArr: JSONArray? = json.optJSONArray("subtitles")
        if (subsArr != null) {
            for (i in 0 until subsArr.length()) {
                val item = subsArr.optJSONObject(i) ?: continue
                val subUrl = item.optString("url", "").trim()
                if (subUrl.isNotBlank()) {
                    subsList.add(
                        SubtitleTrack(
                            url = subUrl,
                            label = item.optString("label", "Altyazı"),
                            lang = item.optString("lang", "tr")
                        )
                    )
                }
            }
        }

        return PlayRequest(
            url = url,
            pageUrl = pageUrl,
            title = title,
            kind = kind,
            positionSec = positionSec,
            headers = headersMap,
            subtitles = subsList,
            isYouTube = isYouTube
        )
    }

    private fun readUntilHeadersEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b == -1) return if (out.size() > 0) out.toByteArray() else null
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return out.toByteArray()
                else -> 0
            }
            if (out.size() > 64 * 1024) return null
        }
    }

    private fun sendResponse(output: OutputStream, statusCode: Int, statusText: String, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.UTF_8))
        if (bodyBytes.isNotEmpty()) {
            output.write(bodyBytes)
        }
        output.flush()
    }
}
