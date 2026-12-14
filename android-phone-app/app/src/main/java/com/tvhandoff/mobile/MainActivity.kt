package com.tvhandoff.mobile

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsStore
    private val api = TvApiClient()
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var versionBadge: TextView
    private lateinit var urlInput: EditText
    private lateinit var webProgress: ProgressBar
    private lateinit var webView: WebView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var btnCastNow: TextView
    private lateinit var btnStreams: TextView
    private lateinit var btnQueue: TextView

    private val capturedStreams = mutableListOf<CapturedStream>()
    private val capturedSubtitles = mutableListOf<CapturedSubtitle>()
    private val streamQueue = mutableListOf<QueueEntry>()
    private val streamProber = StreamProber()
    private val recentRequestHeaders = ConcurrentHashMap<String, Map<String, String>>()
    private val rejectedAdUrls = ConcurrentHashMap.newKeySet<String>()
    private val blockedAdCount = AtomicInteger(0)
    @Volatile
    private var isUserInitiatedNav: Boolean = false
    private var lastTvStatus: TvStatus? = null
    private var currentPageUrl: String = ""
    private var currentPageTitle: String = ""
    @Volatile
    private var lastKnownPlaybackSec: Int = 0
    private var documentStartHookInstalled: Boolean = false
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var mobileUserAgent: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsStore(this)

        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        versionBadge = findViewById(R.id.versionBadge)
        urlInput = findViewById(R.id.urlInput)
        webProgress = findViewById(R.id.webProgress)
        webView = findViewById(R.id.webView)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        btnCastNow = findViewById(R.id.btnCastNow)
        btnStreams = findViewById(R.id.btnStreams)
        btnQueue = findViewById(R.id.btnQueue)

        versionBadge.text = "v${AppVersion.VERSION} · 📜"
        versionBadge.setOnClickListener { showChangelogDialog() }

        findViewById<View>(R.id.tvStatusBar).setOnClickListener { showSettingsDialog() }
        findViewById<View>(R.id.btnSettings).setOnClickListener { showSettingsDialog() }
        findViewById<View>(R.id.btnBookmarks).setOnClickListener { showBookmarksDialog() }
        findViewById<View>(R.id.btnRemote).setOnClickListener { showRemoteDialog() }
        btnQueue.setOnClickListener { showQueueDialog() }
        btnStreams.setOnClickListener { showStreamsDialog() }
        btnCastNow.setOnClickListener { castRecommendedNow() }

        findViewById<View>(R.id.btnBack).setOnClickListener {
            if (webView.canGoBack()) webView.goBack()
        }
        findViewById<View>(R.id.btnReload).setOnClickListener {
            webView.reload()
        }

        urlInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                navigateToInput(urlInput.text.toString())
                hideKeyboard()
                true
            } else {
                false
            }
        }

        setupWebView()
        checkTvConnection()

        if (!handleIncomingIntent(intent)) {
            isUserInitiatedNav = true
            webView.loadUrl(prefs.lastUrl)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return false
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() ?: return false
        val urlMatch = Regex("""https?://\S+""").find(sharedText) ?: return false
        val sharedUrl = urlMatch.value.trimEnd('.', ',', ')', ']')
        val sharedTitle = sharedText.replace(sharedUrl, "").trim().ifBlank { StreamSniffer.extractShortLabel(sharedUrl) }

        if (StreamSniffer.isYouTubeUrl(sharedUrl)) {
            val stream = CapturedStream(
                url = sharedUrl,
                kind = "YOUTUBE",
                isMaster = true,
                priority = 200,
                headers = emptyMap(),
                isYouTube = true
            )
            sendStreamToTv(stream, sharedTitle, sharedUrl, 0)
            isUserInitiatedNav = true
            webView.loadUrl(sharedUrl)
            return true
        }

        val classified = StreamSniffer.classifyStreamUrl(sharedUrl)
        if (classified != null) {
            val stream = CapturedStream(
                url = sharedUrl,
                kind = classified.first,
                isMaster = classified.second,
                priority = StreamSniffer.computePriority(classified.first, sharedUrl, classified.second),
                headers = emptyMap()
            )
            sendStreamToTv(stream, sharedTitle, sharedUrl, 0)
            return true
        }

        // Normal web sayfası paylaşıldıysa dahili tarayıcıda açıp akışı yakala
        isUserInitiatedNav = true
        webView.loadUrl(sharedUrl)
        toast("Sayfa açıldı — videoyu başlatınca TV'ye gönderin")
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        runCatching {
            val defaultUa = WebSettings.getDefaultUserAgent(this)
            if (defaultUa.isNotBlank()) {
                mobileUserAgent = defaultUa.replace("; wv", "")
            }
        }
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.userAgentString = if (prefs.desktopMode) desktopUserAgent else mobileUserAgent

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(JsBridge(), "TVHandoffBridge")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, StreamSniffer.STREAM_HOOK_JS, setOf("*"))
                if (prefs.adBlockEnabled) {
                    WebViewCompat.addDocumentStartJavaScript(webView, AdBlocker.ADBLOCK_JS, setOf("*"))
                }
                documentStartHookInstalled = true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                webProgress.progress = newProgress
                webProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) currentPageTitle = title.trim()
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                customFullscreenView = view
                customViewCallback = callback
                fullscreenContainer.removeAllViews()
                fullscreenContainer.addView(view)
                fullscreenContainer.visibility = View.VISIBLE
            }

            override fun onHideCustomView() {
                fullscreenContainer.removeAllViews()
                fullscreenContainer.visibility = View.GONE
                customViewCallback?.onCustomViewHidden()
                customFullscreenView = null
                customViewCallback = null
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    // intent://, market:// vb. pop-up yönlendirmelerini engelle
                    blockedAdCount.incrementAndGet()
                    return true
                }
                if (prefs.adBlockEnabled && AdBlocker.shouldBlockNavigation(url, currentPageUrl, isUserInitiatedNav)) {
                    blockedAdCount.incrementAndGet()
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                isUserInitiatedNav = false
                if (!url.isNullOrBlank() && url.startsWith("http")) {
                    if (url != currentPageUrl) {
                        clearCapturedMedia()
                        blockedAdCount.set(0)
                    }
                    currentPageUrl = url
                    prefs.lastUrl = url
                    if (!urlInput.hasFocus()) {
                        urlInput.setText(url)
                    }
                    updateCastBarUi()
                }
                injectStreamHook(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) {
                    currentPageUrl = url
                    if (!urlInput.hasFocus()) {
                        urlInput.setText(url)
                    }
                }
                injectStreamHook(view)
                updateCastBarUi()
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (!url.startsWith("http")) return null

                if (prefs.adBlockEnabled && AdBlocker.shouldBlockRequest(url, request.isForMainFrame)) {
                    blockedAdCount.incrementAndGet()
                    if (AdBlocker.isVastUrl(url)) {
                        val emptyVast = """<?xml version="1.0" encoding="UTF-8"?><VAST version="3.0"></VAST>"""
                        return WebResourceResponse(
                            "application/xml",
                            "utf-8",
                            ByteArrayInputStream(emptyVast.toByteArray(Charsets.UTF_8))
                        )
                    }
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }

                val ua = if (prefs.desktopMode) desktopUserAgent else mobileUserAgent
                val headers = StreamSniffer.buildHeaders(url, request.requestHeaders, currentPageUrl, ua)
                if (request.method.equals("GET", ignoreCase = true) && !request.isForMainFrame) {
                    if (recentRequestHeaders.size > 250) recentRequestHeaders.clear()
                    recentRequestHeaders[url] = headers
                }

                if (StreamSniffer.isSubtitleUrl(url)) {
                    recordSubtitle(
                        CapturedSubtitle(
                            url = url,
                            label = StreamSniffer.extractShortLabel(url),
                            headers = headers
                        )
                    )
                    return null
                }

                val classified = StreamSniffer.classifyStreamUrl(url)
                if (classified != null) {
                    val (kind, isMaster) = classified
                    recordStream(
                        CapturedStream(
                            url = url,
                            kind = kind,
                            isMaster = isMaster,
                            priority = StreamSniffer.computePriority(kind, url, isMaster),
                            headers = headers
                        )
                    )
                    // Arka planda kisa reklam HLS/MP4 eleme ve master/boyut teyidi
                    if (request.method.equals("GET", ignoreCase = true)) {
                        streamProber.probeAsync(url, headers, isKnownMedia = true, callback = proberCallback)
                    }
                    return null
                }

                // Uzantisiz veya gizli uzantili (cross-origin iframe dahil) akislari arka planda pasif yokla
                if (StreamSniffer.shouldProbeCandidate(url, request.method, request.isForMainFrame, request.requestHeaders)) {
                    streamProber.probeAsync(url, headers, isKnownMedia = false, callback = proberCallback)
                }
                return null
            }
        }
    }

    private val proberCallback = object : StreamProber.Callback {
        override fun onProbedStream(
            url: String,
            kind: String,
            isMaster: Boolean,
            headers: Map<String, String>,
            durationSec: Double?,
            sizeBytes: Long?
        ) {
            if (StreamSniffer.isAdStreamUrl(url)) return
            val meta = when {
                durationSec != null && durationSec > 0 -> StreamSniffer.formatDurationShort(durationSec)
                sizeBytes != null && sizeBytes > 0 -> StreamSniffer.formatBytesShort(sizeBytes)
                else -> ""
            }
            val priority = StreamSniffer.computePriority(kind, url, isMaster, durationSec, sizeBytes)
            recordStream(
                CapturedStream(
                    url = url,
                    kind = kind,
                    isMaster = isMaster,
                    priority = priority,
                    headers = headers,
                    metaLabel = meta
                )
            )
        }

        override fun onProbedSubtitle(url: String, headers: Map<String, String>) {
            recordSubtitle(
                CapturedSubtitle(
                    url = url,
                    label = StreamSniffer.extractShortLabel(url),
                    headers = headers
                )
            )
        }

        override fun onRejectedAsAd(url: String) {
            rejectedAdUrls.add(url)
            synchronized(capturedStreams) {
                capturedStreams.removeAll { it.url == url }
            }
            mainHandler.post { updateCastBarUi() }
        }
    }

    private fun injectStreamHook(view: WebView?) {
        if (!documentStartHookInstalled) {
            view?.evaluateJavascript(StreamSniffer.STREAM_HOOK_JS, null)
            if (prefs.adBlockEnabled) {
                view?.evaluateJavascript(AdBlocker.ADBLOCK_JS, null)
            }
        }
    }

    inner class JsBridge {
        @JavascriptInterface
        fun onStream(url: String?, kind: String?, isMaster: Boolean, frameUrl: String?, durationSec: Int) {
            if (url.isNullOrBlank() || !url.startsWith("http")) return
            if (StreamSniffer.isAdStreamUrl(url) || StreamSniffer.isAudioOrPreviewPath(url)) return
            if (durationSec in 1 until StreamSniffer.MIN_NON_AD_DURATION_SEC.toInt()) return
            val safeKind = kind?.uppercase() ?: "HLS"
            val ua = if (prefs.desktopMode) desktopUserAgent else mobileUserAgent
            val ref = frameUrl?.takeIf { it.startsWith("http") } ?: currentPageUrl
            val cached = recentRequestHeaders[url]
            val headers = StreamSniffer.buildHeaders(url, cached, ref, ua)
            val durDouble = if (durationSec > 0) durationSec.toDouble() else null
            val priority = StreamSniffer.computePriority(safeKind, url, isMaster, durDouble, null) +
                (if (safeKind == "HLS" || safeKind == "DASH") 10 else 0)
            val meta = if (durDouble != null && durDouble > 0) StreamSniffer.formatDurationShort(durDouble) else ""
            recordStream(
                CapturedStream(
                    url = url,
                    kind = safeKind,
                    isMaster = isMaster,
                    priority = priority,
                    headers = headers,
                    metaLabel = meta
                )
            )
        }

        @JavascriptInterface
        fun onSubtitle(url: String?, frameUrl: String?) {
            if (url.isNullOrBlank() || !url.startsWith("http")) return
            if (StreamSniffer.isBlockedAdUrl(url)) return
            val ua = if (prefs.desktopMode) desktopUserAgent else mobileUserAgent
            val ref = frameUrl?.takeIf { it.startsWith("http") } ?: currentPageUrl
            val cached = recentRequestHeaders[url]
            val headers = StreamSniffer.buildHeaders(url, cached, ref, ua)
            recordSubtitle(
                CapturedSubtitle(
                    url = url,
                    label = StreamSniffer.extractShortLabel(url),
                    headers = headers
                )
            )
        }

        @JavascriptInterface
        fun onPlaybackPosition(positionSec: Int) {
            if (positionSec > 0) {
                lastKnownPlaybackSec = positionSec
            }
        }

        @JavascriptInterface
        fun onAdBlocked() {
            blockedAdCount.incrementAndGet()
        }
    }

    private fun recordStream(stream: CapturedStream) {
        if (rejectedAdUrls.contains(stream.url)) return
        synchronized(capturedStreams) {
            val key = StreamSniffer.extractDedupeKey(stream.url)
            val idx = capturedStreams.indexOfFirst {
                it.url == stream.url || StreamSniffer.extractDedupeKey(it.url) == key
            }
            if (idx >= 0) {
                val existing = capturedStreams[idx]
                val mergedHeaders = existing.headers.toMutableMap()
                mergedHeaders.putAll(stream.headers)
                val mergedMeta = stream.metaLabel.ifBlank { existing.metaLabel }
                val mergedMaster = stream.isMaster || existing.isMaster
                // Eger yeni kayit boyut/sure teyidiyle geldiyse (metaLabel dolu) yeni onceligi esas al
                val mergedPriority = if (stream.metaLabel.isNotBlank() && existing.metaLabel.isBlank()) {
                    stream.priority
                } else {
                    maxOf(stream.priority, existing.priority)
                }
                capturedStreams[idx] = stream.copy(
                    isMaster = mergedMaster,
                    priority = mergedPriority,
                    headers = mergedHeaders,
                    metaLabel = mergedMeta
                )
            } else {
                capturedStreams.add(0, stream)
                if (capturedStreams.size > 20) {
                    capturedStreams.removeAt(capturedStreams.lastIndex)
                }
            }
        }
        mainHandler.post { updateCastBarUi() }
    }

    private fun recordSubtitle(sub: CapturedSubtitle) {
        synchronized(capturedSubtitles) {
            if (capturedSubtitles.none { it.url == sub.url }) {
                capturedSubtitles.add(0, sub)
                if (capturedSubtitles.size > 10) capturedSubtitles.removeAt(capturedSubtitles.lastIndex)
            }
        }
    }

    private fun clearCapturedMedia() {
        synchronized(capturedStreams) { capturedStreams.clear() }
        synchronized(capturedSubtitles) { capturedSubtitles.clear() }
        streamProber.resetForNewPage()
        recentRequestHeaders.clear()
        rejectedAdUrls.clear()
        lastKnownPlaybackSec = 0
        mainHandler.post { updateCastBarUi() }
    }

    private fun getVisibleStreams(): List<CapturedStream> {
        val list = mutableListOf<CapturedStream>()
        if (StreamSniffer.isYouTubeUrl(currentPageUrl)) {
            list.add(
                CapturedStream(
                    url = currentPageUrl,
                    kind = "YOUTUBE",
                    isMaster = true,
                    priority = 250,
                    headers = emptyMap(),
                    isYouTube = true
                )
            )
        }
        val snapshot = synchronized(capturedStreams) { capturedStreams.toList() }
        list.addAll(StreamSniffer.filterVisibleStreams(snapshot))
        return list
    }

    private fun updateCastBarUi() {
        val visible = getVisibleStreams()
        btnStreams.text = "Akış (${visible.size})"
        btnQueue.text = if (streamQueue.isEmpty()) "🎬" else "🎬${streamQueue.size}"

        if (visible.isNotEmpty()) {
            val top = visible.first()
            btnCastNow.setBackgroundResource(R.drawable.bg_btn_primary)
            btnCastNow.setTextColor(Color.parseColor("#052E16"))
            btnCastNow.text = if (top.isYouTube) "📺 YouTube'u TV'de Aç" else "📺 TV'ye Gönder (${top.kind})"
        } else {
            btnCastNow.setBackgroundResource(R.drawable.bg_btn_secondary)
            btnCastNow.setTextColor(Color.parseColor("#94A3B8"))
            btnCastNow.text = "📺 Akış bekleniyor..."
        }
    }

    private fun castRecommendedNow() {
        val visible = getVisibleStreams()
        if (visible.isEmpty()) {
            toast("Henüz akış yakalanmadı. Videoyu 1-2 sn oynatıp tekrar dokunun.")
            return
        }
        castStreamWithVideoProbe(visible.first())
    }

    private fun castStreamWithVideoProbe(stream: CapturedStream) {
        if (!prefs.resumePosition || stream.isYouTube) {
            if (prefs.pauseOnPhone) pauseWebViewVideos()
            val title = currentPageTitle.ifBlank { StreamSniffer.extractShortLabel(stream.url) }
            sendStreamToTv(stream, title, currentPageUrl, 0)
            return
        }

        val probeJs = """
            (function() {
              var vids = Array.prototype.slice.call(document.querySelectorAll('video'));
              var best = 0;
              for (var i = 0; i < vids.length; i++) {
                var t = Math.floor(vids[i].currentTime || 0);
                if (t > best) best = t;
              }
              return best;
            })();
        """.trimIndent()

        webView.evaluateJavascript(probeJs) { result ->
            val topPosSec = result?.trim()?.toIntOrNull() ?: 0
            val posSec = if (topPosSec > 0) topPosSec else lastKnownPlaybackSec
            if (prefs.pauseOnPhone) pauseWebViewVideos()
            val title = currentPageTitle.ifBlank { StreamSniffer.extractShortLabel(stream.url) }
            sendStreamToTv(stream, title, currentPageUrl, posSec)
        }
    }

    private fun pauseWebViewVideos() {
        webView.evaluateJavascript(
            "document.querySelectorAll('video').forEach(function(v){try{v.pause();}catch(_){}});",
            null
        )
    }

    private fun sendStreamToTv(stream: CapturedStream, title: String, pageUrl: String, positionSec: Int) {
        val base = prefs.getTvBaseUrl()
        if (base == null) {
            toast("Önce TV IP adresini girin (⚙)")
            showSettingsDialog()
            return
        }
        val subs = synchronized(capturedSubtitles) { capturedSubtitles.take(1) }
        executor.execute {
            val res = api.play(base, stream, title, pageUrl, positionSec, subs)
            mainHandler.post {
                if (res.isSuccess) {
                    toast("TV'ye gönderildi! Telefonu kapatabilirsin.")
                    mainHandler.postDelayed({ checkTvConnection() }, 900)
                } else {
                    toast("Gönderilemedi: ${res.exceptionOrNull()?.message ?: "Bağlantı hatası"}")
                }
            }
        }
    }

    private fun checkTvConnection() {
        val base = prefs.getTvBaseUrl()
        if (base == null) {
            setStatusDotColor("#64748B")
            statusText.text = "TV IP girin (dokunun)"
            return
        }
        setStatusDotColor("#64748B")
        statusText.text = "TV kontrol ediliyor..."

        executor.execute {
            val status = api.getStatus(base)
            mainHandler.post {
                lastTvStatus = status
                if (status != null && status.ok) {
                    setStatusDotColor("#10B981")
                    val playingPart = if (status.playing) " · ▶" else ""
                    statusText.text = "Bağlı · ${status.deviceName} (v${status.version})$playingPart"
                } else {
                    setStatusDotColor("#EF4444")
                    statusText.text = "TV'ye ulaşılamadı (${prefs.tvIp})"
                }
            }
        }
    }

    private fun setStatusDotColor(hex: String) {
        val bg = statusDot.background
        if (bg is GradientDrawable) {
            bg.setColor(Color.parseColor(hex))
        }
    }

    private fun navigateToInput(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val target = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${android.net.Uri.encode(trimmed)}"
        }
        isUserInitiatedNav = true
        webView.loadUrl(target)
    }

    private fun showStreamsDialog() {
        val visible = getVisibleStreams()
        val items = mutableListOf<String>()
        visible.forEachIndexed { idx, s ->
            val rec = if (idx == 0) "⭐ " else ""
            val master = if (s.isMaster && !s.isYouTube) "★ " else ""
            val meta = if (s.metaLabel.isNotBlank()) " · ${s.metaLabel}" else ""
            items.add("$rec$master[${s.kind}$meta] ${StreamSniffer.extractShortLabel(s.url)}")
        }
        items.add("🌐 Bu Sayfayı TV Tarayıcısında Aç")
        items.add("🔗 Manuel Video Linki Gönder")
        if (visible.isNotEmpty()) items.add("🗑 Yakalanan Listeyi Temizle")

        AlertDialog.Builder(this)
            .setTitle("Yakalanan Akışlar (${visible.size})")
            .setItems(items.toTypedArray()) { _, which ->
                when {
                    which < visible.size -> {
                        val chosen = visible[which]
                        showStreamActionChoice(chosen)
                    }
                    items[which].startsWith("🌐") -> openCurrentInTvBrowser()
                    items[which].startsWith("🔗") -> showManualUrlDialog()
                    else -> {
                        clearCapturedMedia()
                        toast("Liste temizlendi")
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showStreamActionChoice(stream: CapturedStream) {
        val actions = if (stream.isYouTube) {
            arrayOf("📺 TV'de Aç")
        } else {
            arrayOf("📺 TV'de Aç", "➕ İzleme Kuyruğuna Ekle")
        }
        AlertDialog.Builder(this)
            .setTitle(StreamSniffer.extractShortLabel(stream.url))
            .setItems(actions) { _, idx ->
                if (idx == 0) {
                    castStreamWithVideoProbe(stream)
                } else {
                    val subs = synchronized(capturedSubtitles) { capturedSubtitles.take(1) }
                    val entry = QueueEntry(
                        url = stream.url,
                        pageUrl = currentPageUrl,
                        title = currentPageTitle.ifBlank { StreamSniffer.extractShortLabel(stream.url) },
                        kind = stream.kind,
                        headers = stream.headers,
                        subtitles = subs
                    )
                    streamQueue.add(entry)
                    updateCastBarUi()
                    toast("Kuyruğa eklendi (${streamQueue.size} bölüm)")
                }
            }
            .show()
    }

    private fun openCurrentInTvBrowser() {
        val base = prefs.getTvBaseUrl() ?: run {
            toast("Önce TV IP girin")
            return
        }
        val url = currentPageUrl
        if (!url.startsWith("http")) {
            toast("Geçerli bir sayfa açık değil")
            return
        }
        executor.execute {
            val res = api.openUrlInTvBrowser(base, url)
            mainHandler.post {
                if (res.isSuccess) toast("Sayfa TV tarayıcısında açıldı!")
                else toast("Açılamadı: ${res.exceptionOrNull()?.message}")
            }
        }
    }

    private fun showManualUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://.../video.m3u8 veya YouTube linki"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setPadding(40, 28, 40, 28)
        }
        AlertDialog.Builder(this)
            .setTitle("Manuel Video Linki Gönder")
            .setView(input)
            .setPositiveButton("TV'ye Gönder") { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("http")) {
                    val isYt = StreamSniffer.isYouTubeUrl(url)
                    val stream = CapturedStream(
                        url = url,
                        kind = if (isYt) "YOUTUBE" else "VIDEO",
                        isMaster = true,
                        priority = 100,
                        headers = emptyMap(),
                        isYouTube = isYt
                    )
                    sendStreamToTv(stream, StreamSniffer.extractShortLabel(url), url, 0)
                } else {
                    toast("Geçerli bir http/https linki girin")
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showBookmarksDialog() {
        val bookmarks = prefs.getBookmarks()
        val labels = bookmarks.map { "★ ${it.title}\n${it.url}" }.toMutableList()
        labels.add("➕ Bu Sayfayı Yer İmlerine Ekle")

        AlertDialog.Builder(this)
            .setTitle("Yer İmleri")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which < bookmarks.size) {
                    isUserInitiatedNav = true
                    webView.loadUrl(bookmarks[which].url)
                } else {
                    if (currentPageUrl.startsWith("http")) {
                        val title = currentPageTitle.ifBlank { StreamSniffer.extractShortLabel(currentPageUrl) }
                        bookmarks.add(0, BookmarkItem(title, currentPageUrl))
                        prefs.saveBookmarks(bookmarks)
                        toast("Yer imlerine eklendi: $title")
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showQueueDialog() {
        if (streamQueue.isEmpty()) {
            toast("İzleme kuyruğu boş. Akışlar menüsünden '+ İzleme Kuyruğuna Ekle' seçin.")
            return
        }
        val labels = streamQueue.mapIndexed { idx, q -> "${idx + 1}. ${q.title}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("İzleme Kuyruğu (${streamQueue.size})")
            .setItems(labels) { _, which ->
                streamQueue.removeAt(which)
                updateCastBarUi()
                toast("Kuyruktan kaldırıldı")
            }
            .setPositiveButton("▶ TV'ye Gönder") { _, _ -> sendQueueToTv(false) }
            .setNeutralButton("+ TV'ye Ekle") { _, _ -> sendQueueToTv(true) }
            .setNegativeButton("Temizle") { _, _ ->
                streamQueue.clear()
                updateCastBarUi()
                toast("Kuyruk temizlendi")
            }
            .show()
    }

    private fun sendQueueToTv(append: Boolean) {
        val base = prefs.getTvBaseUrl() ?: run {
            toast("Önce TV IP girin")
            return
        }
        val copy = streamQueue.toList()
        executor.execute {
            val res = api.sendQueue(base, copy, append)
            mainHandler.post {
                if (res.isSuccess) {
                    if (prefs.pauseOnPhone) pauseWebViewVideos()
                    toast("${copy.size} bölüm TV kuyruğuna gönderildi!")
                    mainHandler.postDelayed({ checkTvConnection() }, 900)
                } else {
                    toast("Kuyruk gönderilemedi: ${res.exceptionOrNull()?.message}")
                }
            }
        }
    }

    private fun showRemoteDialog() {
        val base = prefs.getTvBaseUrl() ?: run {
            toast("Önce TV IP girin")
            return
        }
        val st = lastTvStatus
        val titleLine = if (st != null && st.playing) {
            "${st.title}\n${formatTime(st.positionSec)} / ${formatTime(st.durationSec)}"
        } else {
            "TV Uzaktan Kumanda"
        }
        val actions = arrayOf(
            "⏯ Oynat / Duraklat",
            "⏪ -15 saniye",
            "⏩ +15 saniye",
            "⏮ Önceki Bölüm",
            "⏭ Sonraki Bölüm",
            "⏹ Durdur",
            "🗑 TV Kuyruğunu Temizle"
        )
        AlertDialog.Builder(this)
            .setTitle(titleLine)
            .setItems(actions) { _, idx ->
                val cur = lastTvStatus?.positionSec ?: 0
                val (act, pos) = when (idx) {
                    0 -> "toggle" to null
                    1 -> "seek" to maxOf(0, cur - 15)
                    2 -> "seek" to (cur + 15)
                    3 -> "prev" to null
                    4 -> "next" to null
                    5 -> "stop" to null
                    else -> "clear_queue" to null
                }
                executor.execute {
                    api.sendControl(base, act, pos)
                    mainHandler.postDelayed({ checkTvConnection() }, 400)
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 28, 48, 12)
        }
        val ipInput = EditText(this).apply {
            hint = "TV IP (örn. 192.168.1.195)"
            setText(prefs.tvIp)
        }
        val portInput = EditText(this).apply {
            hint = "Port (8765)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.tvPort.toString())
        }
        val cbResume = CheckBox(this).apply {
            text = "Kaldığım saniyeden başlat"
            isChecked = prefs.resumePosition
        }
        val cbPause = CheckBox(this).apply {
            text = "TV'ye gönderince telefonda duraklat"
            isChecked = prefs.pauseOnPhone
        }
        val cbAdBlock = CheckBox(this).apply {
            val blocked = blockedAdCount.get()
            text = if (blocked > 0) "Reklam & pop-up engelleyici (🛡 $blocked engellendi)" else "Reklam & pop-up engelleyici (Kalkan)"
            isChecked = prefs.adBlockEnabled
        }
        val cbDesktop = CheckBox(this).apply {
            text = "Masaüstü tarayıcı modu (Desktop UA)"
            isChecked = prefs.desktopMode
        }

        layout.addView(ipInput)
        layout.addView(portInput)
        layout.addView(cbResume)
        layout.addView(cbPause)
        layout.addView(cbAdBlock)
        layout.addView(cbDesktop)

        AlertDialog.Builder(this)
            .setTitle("TV Handoff Ayarları")
            .setView(layout)
            .setPositiveButton("Kaydet & Test Et") { _, _ ->
                val desktopChanged = prefs.desktopMode != cbDesktop.isChecked
                val adBlockChanged = prefs.adBlockEnabled != cbAdBlock.isChecked
                prefs.tvIp = ipInput.text.toString().trim()
                prefs.tvPort = portInput.text.toString().trim().toIntOrNull() ?: 8765
                prefs.resumePosition = cbResume.isChecked
                prefs.pauseOnPhone = cbPause.isChecked
                prefs.adBlockEnabled = cbAdBlock.isChecked
                prefs.desktopMode = cbDesktop.isChecked
                if (desktopChanged) {
                    webView.settings.userAgentString = if (prefs.desktopMode) desktopUserAgent else mobileUserAgent
                }
                if (desktopChanged || adBlockChanged) {
                    webView.reload()
                }
                checkTvConnection()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showChangelogDialog() {
        val sb = StringBuilder()
        AppVersion.CHANGELOG.forEach { entry ->
            sb.append("v${entry.version} — ${entry.date}\n")
            entry.changes.forEach { sb.append("• $it\n") }
            sb.append("\n")
        }
        val tv = TextView(this).apply {
            text = sb.toString().trim()
            setPadding(48, 28, 48, 28)
            textSize = 13f
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("📜 Sürüm Geçmişi (v${AppVersion.VERSION})")
            .setView(scroll)
            .setPositiveButton("Tamam", null)
            .show()
    }

    private fun formatTime(sec: Int): String {
        val s = maxOf(0, sec)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, r) else String.format("%02d:%02d", m, r)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(urlInput.windowToken, 0)
        urlInput.clearFocus()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (customFullscreenView != null) {
            webView.webChromeClient?.onHideCustomView()
        } else if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }
}
