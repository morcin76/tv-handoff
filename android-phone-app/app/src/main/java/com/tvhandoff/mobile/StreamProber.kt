package com.tvhandoff.mobile

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * WebView'in ag yiginini hic engellemeden (shouldInterceptRequest null doner)
 * arka planda aday URL'lerin Content-Type ve ilk 16KB icerigini (#EXTM3U, <MPD, WEBVTT, MP4)
 * yoklayan pasif akis tespit motoru. Cross-origin iframe'lerdeki gizli/uzantisiz akislari yakalar
 * ve kisa reklam kliplerini (HLS < 75sn veya MP4 < 350KB) otomatik eler.
 */
class StreamProber {

    interface Callback {
        fun onProbedStream(
            url: String,
            kind: String,
            isMaster: Boolean,
            headers: Map<String, String>,
            durationSec: Double?,
            sizeBytes: Long?
        )
        fun onProbedSubtitle(url: String, headers: Map<String, String>)
        fun onRejectedAsAd(url: String)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val executor = Executors.newFixedThreadPool(3)
    private val probedUrls = ConcurrentHashMap.newKeySet<String>()
    private val pageProbeCount = AtomicInteger(0)
    @Volatile
    private var pageGeneration = 0

    fun resetForNewPage() {
        pageGeneration++
        probedUrls.clear()
        pageProbeCount.set(0)
    }

    fun probeAsync(
        url: String,
        headers: Map<String, String>,
        isKnownMedia: Boolean,
        callback: Callback
    ) {
        if (!probedUrls.add(url)) return
        // Bilinmeyen adaylar icin sayfa basina max 65 probe limiti; bilinen medya (reklam/master teyidi) her zaman calisir
        if (!isKnownMedia && pageProbeCount.incrementAndGet() > 65) return

        val gen = pageGeneration
        executor.execute {
            if (gen != pageGeneration) return@execute
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .get()
                    .header("Range", "bytes=0-16383")

                headers.forEach { (k, v) ->
                    if (!k.equals("range", ignoreCase = true) && v.isNotBlank()) {
                        runCatching { reqBuilder.header(k, v) }
                    }
                }

                client.newCall(reqBuilder.build()).execute().use { res ->
                    if (gen != pageGeneration) return@use
                    if (!res.isSuccessful) return@use

                    val ct = (res.header("Content-Type") ?: "").lowercase()
                    val totalBytes = parseTotalBytes(res.header("Content-Range"), res.header("Content-Length"))

                    // Altyazi Content-Type
                    if (ct.contains("text/vtt") || ct.contains("x-subrip") || ct.contains("text/srt")) {
                        callback.onProbedSubtitle(url, headers)
                        return@use
                    }

                    // Ilk en fazla 16KB'i oku
                    val bytes = readPrefixBytes(res, 16384)
                    if (gen != pageGeneration) return@use

                    val headText = try {
                        String(bytes, Charsets.UTF_8)
                    } catch (_: Exception) {
                        ""
                    }
                    val trimmedHead = headText.trimStart()

                    // 1) #EXTM3U (uzantisi ne olursa olsun — .txt, .png, uzantisiz, .php, .m3u8)
                    if (trimmedHead.startsWith("#EXTM3U") || ct.contains("mpegurl")) {
                        val isMaster = headText.contains("#EXT-X-STREAM-INF", ignoreCase = true)
                        val dur = if (isMaster) null else StreamSniffer.parseHlsDurationSec(headText)
                        if (!isMaster && dur != null && dur > 0.0 && dur < StreamSniffer.MIN_NON_AD_DURATION_SEC) {
                            callback.onRejectedAsAd(url)
                            return@use
                        }
                        callback.onProbedStream(url, "HLS", isMaster, headers, dur, null)
                        return@use
                    }

                    // 2) WEBVTT
                    if (trimmedHead.startsWith("WEBVTT")) {
                        callback.onProbedSubtitle(url, headers)
                        return@use
                    }

                    // 3) DASH (<MPD)
                    if (ct.contains("dash+xml") ||
                        trimmedHead.startsWith("<MPD") ||
                        (trimmedHead.startsWith("<?xml") && trimmedHead.contains("<MPD"))
                    ) {
                        callback.onProbedStream(url, "DASH", true, headers, null, null)
                        return@use
                    }

                    // 4) Dogrudan Video (MP4 / WEBM / MKV) — Content-Type veya MP4 'ftyp' magic bytes
                    val isMp4Magic = bytes.size >= 8 &&
                        bytes[4] == 'f'.code.toByte() &&
                        bytes[5] == 't'.code.toByte() &&
                        bytes[6] == 'y'.code.toByte() &&
                        bytes[7] == 'p'.code.toByte()

                    val videoKind = when {
                        ct.contains("video/mp4") || ct.contains("video/quicktime") || isMp4Magic -> "MP4"
                        ct.contains("video/webm") -> "WEBM"
                        ct.contains("matroska") -> "MKV"
                        else -> null
                    }

                    if (videoKind != null) {
                        if (totalBytes != null && totalBytes in 1 until StreamSniffer.MIN_NON_AD_MP4_BYTES) {
                            callback.onRejectedAsAd(url)
                            return@use
                        }
                        callback.onProbedStream(url, videoKind, false, headers, null, totalBytes)
                    }
                }
            } catch (_: Exception) {
                // Probe hatalari sessizce yok sayilir
            }
        }
    }

    private fun readPrefixBytes(res: okhttp3.Response, maxBytes: Int): ByteArray {
        val body = res.body ?: return ByteArray(0)
        val input = body.byteStream()
        val buf = ByteArray(maxBytes)
        var offset = 0
        try {
            while (offset < maxBytes) {
                val n = input.read(buf, offset, maxBytes - offset)
                if (n <= 0) break
                offset += n
            }
        } catch (_: Exception) {
            // Kismi okuma yeterli
        }
        return if (offset == buf.size) buf else buf.copyOf(offset)
    }

    private fun parseTotalBytes(contentRange: String?, contentLength: String?): Long? {
        if (!contentRange.isNullOrBlank()) {
            val slash = contentRange.lastIndexOf('/')
            if (slash >= 0 && slash + 1 < contentRange.length) {
                val total = contentRange.substring(slash + 1).trim().toLongOrNull()
                if (total != null && total > 0) return total
            }
        }
        return contentLength?.trim()?.toLongOrNull()?.takeIf { it > 0 }
    }
}
