package com.tvhandoff.mobile

import android.net.Uri
import android.webkit.CookieManager

object StreamSniffer {

    private val MEDIA_URL_REGEX = Regex("""\.(m3u8?|mpd|mp4|m4v|webm|mkv)(\?.*|#.*|$)""", RegexOption.IGNORE_CASE)
    private val DISGUISED_HLS_REGEX = Regex(
        """(/hls/|/m3u8/|[?&][^=]*=.*m3u8|(?:^|/)(?:master|playlist|manifest|index|stream|nm|nl)\.(?:txt|m3u|php|bin|dat)(?:\?.*|#.*|$))""",
        RegexOption.IGNORE_CASE
    )
    private val SUBTITLE_URL_REGEX = Regex("""\.(vtt|srt)(\?.*|#.*|$)""", RegexOption.IGNORE_CASE)
    private val SEGMENT_IGNORE_REGEX = Regex(
        """\.(ts|m4s|m4a|aac|mp3|ogg|opus|wav|flac|jpg|jpeg|png|webp|gif|css|js|woff2?|ttf|eot|svg|ico)(\?.*|#.*|$)""",
        RegexOption.IGNORE_CASE
    )
    private val PROBE_SKIP_EXT_REGEX = Regex(
        """\.(ts|m4s|m4a|aac|mp3|ogg|opus|wav|flac|css|js|mjs|map|woff2?|ttf|eot|svg|ico|html?|json)(\?.*|#.*|$)""",
        RegexOption.IGNORE_CASE
    )
    // Sadece URI host uzerinde eslesir (sayfa yollarindaki dizi adlariyla cakismaz)
    private val TRACKING_OR_AD_HOST_REGEX = Regex(
        """(doubleclick|googlesyndication|google-analytics|googletagmanager|adservice|adserver|adsystem|imasdk|ima3|analytics|telemetry|beacon|pixel|jwpltx|pubmatic|rubiconproject|openx|taboola|outbrain|exoclick|juicyads|trafficjunky|popads|propellerads|adnxs|criteo|spotx|springserve|aniview|vidazoo|mgid|popcash|hilltopads|clickadu|adsterra|bet365|1xbet|mc\.yandex\.ru|yandex\.ru/metrika|adcash|popunder|pushwoosh|onesignal)""",
        RegexOption.IGNORE_CASE
    )
    // Reklam/bahis video akislarini elemek icin (host + path uzerinde eslesir)
    private val AD_MEDIA_REGEX = Regex(
        """(^|[/_.\-])(vast|vpaid|preroll|pre[-_]?roll|midroll|mid[-_]?roll|postroll|post[-_]?roll|ad[-_]?break|advert|commercial|reklam|promo[-_]?ad|videoad|advideo|ads|sponsor|bahis|casino|betting|1xbet|bet365|betwon|holigan|matbet|jojobet|grandpasha|casibom|sahabet|onwin|rexbet|bets10|mobilbahis|jetbahis|discountcasino)([/_.\-]|$)""",
        RegexOption.IGNORE_CASE
    )
    // Sadece path uzerinde eslesir (query string'deki ?subtitle=tr gibi parametreleri yanlislikla elemez)
    private val AUDIO_OR_PREVIEW_REGEX = Regex(
        """(^|[/_.\-])(audio[-_]?only|video[-_]?only|a[-_]?only|v[-_]?only|audio|sound|voice|aac|mp3|opus|subtitle|subtitles|caption|captions|thumb|thumbs|thumbnail|sprite|preview|teaser|storyboard)([/_.\-]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val MASTER_HLS_REGEX = Regex(
        """(^|[/_.\-])(master|playlist|manifest|index|nm\.php)([/_.\-?]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val CHILD_HLS_REGEX = Regex(
        """(^|[/_.\-])(nl\.php|chunklist|prog_index|media[_-]?\d*|variant|rendition|subplaylist|sublist[_-]?\d*|720p?|1080p?|480p?|360p?|240p?|1440p?|2160p?|4k|hd|sd)([/_.\-?]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val YOUTUBE_REGEX = Regex(
        """^https?://(www\.|m\.)?(youtube\.com/(watch|shorts|live)|youtu\.be/)""",
        RegexOption.IGNORE_CASE
    )
    private val EXTINF_REGEX = Regex("""#EXTINF:\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)

    // Kisa reklam/intro kliplerini otomatik elemek icin esik (saniye)
    const val MIN_NON_AD_DURATION_SEC = 75.0
    const val MIN_NON_AD_MP4_BYTES = 350_000L
    const val SMALL_MP4_AD_SUSPECT_BYTES = 8_000_000L

    fun isYouTubeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return YOUTUBE_REGEX.containsMatchIn(url)
    }

    fun isBlockedAdUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull() ?: return false
        return TRACKING_OR_AD_HOST_REGEX.containsMatchIn(host)
    }

    fun isAdStreamUrl(url: String): Boolean {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: ""
        val path = u.path?.lowercase() ?: ""
        if (TRACKING_OR_AD_HOST_REGEX.containsMatchIn(host)) return true
        val hostAndPath = "$host$path"
        return AD_MEDIA_REGEX.containsMatchIn(hostAndPath)
    }

    fun isAudioOrPreviewPath(url: String): Boolean {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val path = u.path?.lowercase() ?: return false
        if (MASTER_HLS_REGEX.containsMatchIn(path)) return false
        return AUDIO_OR_PREVIEW_REGEX.containsMatchIn(path)
    }

    fun isSubtitleUrl(url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (isBlockedAdUrl(url)) return false
        return SUBTITLE_URL_REGEX.containsMatchIn(url)
    }

    fun classifyStreamUrl(url: String): Pair<String, Boolean>? {
        if (!url.startsWith("http")) return null
        if (isAdStreamUrl(url)) return null
        if (isAudioOrPreviewPath(url)) return null
        if (SEGMENT_IGNORE_REGEX.containsMatchIn(url)) return null

        val lower = url.lowercase()
        val isMedia = MEDIA_URL_REGEX.containsMatchIn(lower)
        val isDisguisedHls = DISGUISED_HLS_REGEX.containsMatchIn(lower)
        if (!isMedia && !isDisguisedHls) return null

        val kind = when {
            isDisguisedHls || Regex("""\.m3u8?(\?|$|#)""").containsMatchIn(lower) -> "HLS"
            Regex("""\.mpd(\?|$|#)""").containsMatchIn(lower) -> "DASH"
            Regex("""\.(mp4|m4v)(\?|$|#)""").containsMatchIn(lower) -> "MP4"
            Regex("""\.webm(\?|$|#)""").containsMatchIn(lower) -> "WEBM"
            Regex("""\.mkv(\?|$|#)""").containsMatchIn(lower) -> "MKV"
            else -> "VIDEO"
        }
        val isMaster = (kind == "HLS" || kind == "DASH") &&
            !CHILD_HLS_REGEX.containsMatchIn(lower) &&
            MASTER_HLS_REGEX.containsMatchIn(lower)

        return kind to isMaster
    }

    /**
     * shouldInterceptRequest icinde arka plan pasif probe (Content-Type + #EXTM3U / <MPD / WEBVTT / MP4)
     * yapilmaya deger aday istekleri secer. Normal gorsel/script/css/html isteklerini eler.
     */
    fun shouldProbeCandidate(
        url: String,
        method: String?,
        isMainFrame: Boolean,
        requestHeaders: Map<String, String>?
    ): Boolean {
        if (isMainFrame) return false
        if (!url.startsWith("http")) return false
        if (!method.equals("GET", ignoreCase = true)) return false
        if (isAdStreamUrl(url)) return false
        if (isAudioOrPreviewPath(url)) return false
        if (PROBE_SKIP_EXT_REGEX.containsMatchIn(url)) return false

        val headersLower = requestHeaders?.entries?.associate { it.key.lowercase() to it.value.lowercase() } ?: emptyMap()
        val fetchDest = headersLower["sec-fetch-dest"] ?: ""
        if (fetchDest in setOf("image", "style", "script", "font", "document", "iframe", "frame", "worker", "manifest", "object", "embed")) {
            return false
        }
        val accept = headersLower["accept"] ?: ""
        if (accept.startsWith("image/") || accept.startsWith("text/css") || accept.startsWith("text/html")) {
            return false
        }

        // Resim uzantisi varsa sadece XHR/fetch (Sec-Fetch-Dest: empty veya Accept: */*) ise probe et
        val isImageExt = Regex("""\.(jpg|jpeg|png|webp|gif)(\?.*|#.*|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url)
        if (isImageExt) {
            return fetchDest == "empty" || accept == "*/*"
        }

        return true
    }

    /**
     * Media HLS (#EXT-X-ENDLIST iceren, master olmayan) playlist'in toplam suresini saniye cinsinden doner.
     * Master playlist veya canli yayin ise null doner.
     */
    fun parseHlsDurationSec(text: String): Double? {
        if (text.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return null
        if (!text.contains("#EXT-X-ENDLIST", ignoreCase = true)) return null
        var total = 0.0
        var count = 0
        for (m in EXTINF_REGEX.findAll(text)) {
            val v = m.groupValues.getOrNull(1)?.toDoubleOrNull() ?: continue
            total += v
            count++
        }
        return if (count > 0) total else null
    }

    fun computePriority(kind: String, url: String, isMaster: Boolean, durationSec: Double? = null, sizeBytes: Long? = null): Int {
        var score = when (kind) {
            "HLS" -> 100
            "DASH" -> 90
            "MP4" -> 70
            else -> 50
        }
        val lower = url.lowercase()
        if (isMaster) {
            score += 65
        } else if (kind == "HLS" && CHILD_HLS_REGEX.containsMatchIn(lower)) {
            score -= 30
        }
        if (durationSec != null && durationSec >= 300.0) {
            score += 35
        }
        if (kind == "MP4" || kind == "WEBM" || kind == "MKV") {
            if (sizeBytes != null && sizeBytes > 0) {
                when {
                    sizeBytes < SMALL_MP4_AD_SUSPECT_BYTES -> score = minOf(score, 25)
                    sizeBytes >= 25_000_000L -> score += 45
                }
            }
        }
        return score
    }

    fun formatBytesShort(bytes: Long): String {
        if (bytes <= 0) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) String.format("%.1f GB", mb / 1024.0)
        else if (mb >= 1.0) String.format("%.1f MB", mb)
        else String.format("%d KB", bytes / 1024)
    }

    fun formatDurationShort(sec: Double): String {
        val s = sec.toInt()
        if (s <= 0) return ""
        val min = s / 60
        return if (min >= 60) "${min / 60}s ${min % 60}dk" else "${min}dk"
    }

    fun buildHeaders(url: String, requestHeaders: Map<String, String>?, fallbackPageUrl: String?, userAgent: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        requestHeaders?.forEach { (k, v) ->
            val lower = k.lowercase()
            if (lower in setOf("referer", "origin", "user-agent", "cookie", "authorization") && v.isNotBlank()) {
                out[k] = v
            }
        }
        if (out.keys.none { it.equals("user-agent", true) } && userAgent.isNotBlank()) {
            out["User-Agent"] = userAgent
        }
        if (out.keys.none { it.equals("referer", true) } && !fallbackPageUrl.isNullOrBlank() && fallbackPageUrl.startsWith("http")) {
            out["Referer"] = fallbackPageUrl
        }
        if (out.keys.none { it.equals("origin", true) }) {
            val ref = out.entries.firstOrNull { it.key.equals("referer", true) }?.value ?: fallbackPageUrl
            val origin = extractOrigin(ref)
            if (origin != null) out["Origin"] = origin
        }
        if (out.keys.none { it.equals("cookie", true) }) {
            try {
                val cookie = CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrBlank()) out["Cookie"] = cookie
            } catch (_: Exception) {}
        }
        return out
    }

    fun extractOrigin(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            val u = Uri.parse(url)
            if (u.scheme != null && u.host != null) {
                val portPart = if (u.port > 0) ":${u.port}" else ""
                "${u.scheme}://${u.host}$portPart"
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun extractDedupeKey(url: String): String {
        return try {
            val u = Uri.parse(url)
            val base = "${u.scheme}://${u.host}${u.path ?: ""}".lowercase()
            // Sadece dinamik/token query parametrelerini at, kimlik (id/v/file) parametrelerini koru
            val volatileParams = setOf("t", "ts", "time", "expires", "exp", "token", "sig", "signature", "hash", "hdnea", "st", "e", "_", "rnd", "rand", "cb")
            val kept = u.queryParameterNames
                .filter { it.lowercase() !in volatileParams }
                .sorted()
                .mapNotNull { k -> u.getQueryParameter(k)?.let { v -> "$k=$v" } }
            if (kept.isEmpty()) base else "$base?${kept.joinToString("&").lowercase()}"
        } catch (_: Exception) {
            url.lowercase()
        }
    }

    fun extractShortLabel(url: String): String {
        return try {
            val u = Uri.parse(url)
            val tail = u.lastPathSegment?.takeIf { it.isNotBlank() } ?: (u.host ?: url)
            "${u.host ?: ""} / $tail"
        } catch (_: Exception) {
            url
        }
    }

    fun filterVisibleStreams(streams: List<CapturedStream>): List<CapturedStream> {
        val masterHosts = streams
            .filter { it.isMaster }
            .mapNotNull { runCatching { Uri.parse(it.url).host?.lowercase() }.getOrNull() }
            .toSet()

        val filtered = streams.filter { s ->
            val host = runCatching { Uri.parse(s.url).host?.lowercase() }.getOrNull()
            !(s.kind == "HLS" && !s.isMaster && host != null && host in masterHosts)
        }
        return (if (filtered.isNotEmpty()) filtered else streams)
            .sortedWith(compareByDescending<CapturedStream> { it.priority }.thenByDescending { it.capturedAt })
    }

    // Tum frame'lerde (cross-origin iframe'ler dahil!) document_start aninda calisan kanca:
    // 1) fetch() / XHR yanitlarinda #EXTM3U (master + sure bazli reklam eleme), <MPD, WEBVTT tespiti
    // 2) <video> elementlerinde gercek uzun video (duration >= 75 sn) tespiti ve kaldigin saniye bildirimi
    val STREAM_HOOK_JS: String = """
        (function() {
          if (window.__tvHandoffMobileHooked) return;
          window.__tvHandoffMobileHooked = true;
          var SKIP_URL = /\.(js|css|woff2?|ttf|eot|svg|ico|ts|m4s|mp3|aac|ogg|opus)(\?.*|#.*|${'$'})/i;
          var SKIP_CT = /^(video\/|audio\/|font\/|text\/css|application\/javascript|text\/javascript)/i;
          var reported = {};
          var lastPosSent = 0;

          function report(kind, url, isMaster, durationSec) {
            if (!url || !/^https?:\/\//i.test(url)) return;
            var key = kind + '|' + url + '|' + (isMaster ? '1' : '0');
            if (reported[key]) return;
            reported[key] = true;
            try {
              if (window.TVHandoffBridge) {
                if (kind === 'SUB') {
                  window.TVHandoffBridge.onSubtitle(url, window.location.href);
                } else {
                  window.TVHandoffBridge.onStream(url, kind, !!isMaster, window.location.href, typeof durationSec === 'number' ? Math.floor(durationSec) : -1);
                }
              }
            } catch (_) {}
          }

          function calcHlsDuration(txt) {
            if (txt.indexOf('#EXT-X-ENDLIST') === -1) return -1;
            var re = /#EXTINF:\s*([0-9]+(?:\.[0-9]+)?)/gi;
            var m, total = 0, count = 0;
            while ((m = re.exec(txt)) !== null) {
              var v = parseFloat(m[1]);
              if (!isNaN(v)) { total += v; count++; }
            }
            return count > 0 ? total : -1;
          }

          function inspect(url, txt) {
            if (!txt || typeof txt !== 'string') return;
            var head = txt.slice(0, 2048).replace(/^\s+/, '');
            if (head.indexOf('#EXTM3U') === 0) {
              var isMaster = txt.indexOf('#EXT-X-STREAM-INF') !== -1;
              if (isMaster) {
                report('HLS', url, true, -1);
              } else {
                var dur = calcHlsDuration(txt);
                // 75 sn'den kisa bitmis HLS listesi neredeyse kesin reklam/intro klibidir
                if (dur > 0 && dur < 75) return;
                report('HLS', url, false, dur);
              }
            } else if (head.indexOf('WEBVTT') === 0) {
              report('SUB', url, false, -1);
            } else if (head.indexOf('<MPD') === 0 || (head.indexOf('<?xml') === 0 && head.indexOf('<MPD') !== -1)) {
              report('DASH', url, true, -1);
            }
          }

          var origFetch = window.fetch;
          if (typeof origFetch === 'function') {
            window.fetch = function() {
              var args = arguments;
              var p = origFetch.apply(this, args);
              try {
                p.then(function(res) {
                  if (!res || !res.ok || res.type === 'opaque') return;
                  var url = res.url || (typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url)) || '';
                  if (!/^https?:\/\//i.test(url) || SKIP_URL.test(url)) return;
                  var ct = (res.headers && res.headers.get('content-type')) || '';
                  if (ct && SKIP_CT.test(ct)) return;
                  var cl = parseInt((res.headers && res.headers.get('content-length')) || '0', 10);
                  if (!isNaN(cl) && cl > 524288) return;
                  res.clone().text().then(function(t) { inspect(url, t); }).catch(function(){});
                }).catch(function(){});
              } catch (_) {}
              return p;
            };
          }

          var origOpen = XMLHttpRequest.prototype.open;
          var origSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function(m, u) {
            try { this.__tvhUrl = typeof u === 'string' ? new URL(u, window.location.href).href : ''; } catch (_) { this.__tvhUrl = ''; }
            return origOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function() {
            try {
              this.addEventListener('load', function() {
                try {
                  if (this.status < 200 || this.status >= 400) return;
                  var url = this.responseURL || this.__tvhUrl || '';
                  if (!/^https?:\/\//i.test(url) || SKIP_URL.test(url)) return;
                  if (this.responseType === '' || this.responseType === 'text') {
                    if (typeof this.responseText === 'string' && this.responseText.length > 6 && this.responseText.length <= 524288) {
                      inspect(url, this.responseText);
                    }
                  } else if (this.responseType === 'arraybuffer' && this.response && this.response.byteLength > 6 && this.response.byteLength <= 524288) {
                    var txt = new TextDecoder('utf-8').decode(new Uint8Array(this.response, 0, Math.min(this.response.byteLength, 16384)));
                    inspect(url, txt);
                  }
                } catch (_) {}
              });
            } catch (_) {}
            return origSend.apply(this, arguments);
          };

          // <video> elementlerini izle (direct MP4/HLS ve cross-origin iframe kaldigin saniye)
          function checkVideoEl(v) {
            if (!v) return;
            try {
              var src = v.currentSrc || v.src || '';
              var dur = v.duration;
              if (/^https?:\/\//i.test(src)) {
                if (!isNaN(dur) && isFinite(dur) && dur > 0 && dur < 75) {
                  // Kisa reklam videosu — atla
                  return;
                }
                var kind = /\.m3u8?(\?|$|#)/i.test(src) ? 'HLS' : (/\.mpd(\?|$|#)/i.test(src) ? 'DASH' : 'MP4');
                report(kind, src, false, (!isNaN(dur) && isFinite(dur)) ? dur : -1);
              }
            } catch (_) {}
          }

          document.addEventListener('loadedmetadata', function(e) {
            if (e.target && e.target.tagName === 'VIDEO') checkVideoEl(e.target);
          }, true);
          document.addEventListener('playing', function(e) {
            if (e.target && e.target.tagName === 'VIDEO') checkVideoEl(e.target);
          }, true);
          document.addEventListener('timeupdate', function(e) {
            try {
              var v = e.target;
              if (!v || v.tagName !== 'VIDEO') return;
              var dur = v.duration;
              if (!isNaN(dur) && isFinite(dur) && dur > 0 && dur < 75) return;
              var now = Date.now();
              if (now - lastPosSent > 2500 && v.currentTime > 1 && window.TVHandoffBridge) {
                lastPosSent = now;
                window.TVHandoffBridge.onPlaybackPosition(Math.floor(v.currentTime));
              }
            } catch (_) {}
          }, true);
        })();
    """.trimIndent()
}
