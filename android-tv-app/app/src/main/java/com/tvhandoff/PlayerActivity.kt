package com.tvhandoff

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

class PlayerActivity : AppCompatActivity(), PlayerController {

    private lateinit var playerView: PlayerView
    private lateinit var overlayHeader: View
    private lateinit var tvOverlayTitle: TextView
    private lateinit var tvOverlayHint: TextView

    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var currentRequest: PlayRequest? = null
    private val queue = ArrayList<PlayRequest>()
    private var queueIndex: Int = 0

    private var currentPlaybackSpeed: Float = 1.0f
    private var currentRepeatOne: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var ticksSinceHistorySave: Int = 0
    @Volatile private var cachedPositionSec: Long = 0L
    @Volatile private var cachedDurationSec: Long = 0L
    @Volatile private var cachedPaused: Boolean = false

    private val progressUpdater = object : Runnable {
        override fun run() {
            val p = player
            if (p != null) {
                cachedPositionSec = (p.currentPosition.coerceAtLeast(0L)) / 1000L
                val d = p.duration
                cachedDurationSec = if (d > 0L) d / 1000L else 0L
                cachedPaused = !p.isPlaying
                ticksSinceHistorySave++
                if (ticksSinceHistorySave >= 15) {
                    ticksSinceHistorySave = 0
                    saveCurrentProgressToHistory()
                }
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        overlayHeader = findViewById(R.id.overlayHeader)
        tvOverlayTitle = findViewById(R.id.tvOverlayTitle)
        tvOverlayHint = findViewById(R.id.tvOverlayHint)

        applySavedSubtitleAppearance()
        applySavedResizeMode()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val queueReq = extractQueueRequest(intent)
        if (queueReq != null && queueReq.items.isNotEmpty()) {
            saveCurrentProgressToHistory()
            queue.clear()
            queue.addAll(queueReq.items)
            queueIndex = queueReq.startIndex.coerceIn(0, queue.size - 1)
            syncQueueState()
            startPlayback(queue[queueIndex])
            return
        }

        val request = extractPlayRequest(intent)
        if (request == null) {
            finish()
            return
        }
        saveCurrentProgressToHistory()
        queue.clear()
        queue.add(request)
        queueIndex = 0
        syncQueueState()
        startPlayback(request)
    }

    @Suppress("DEPRECATION")
    private fun extractPlayRequest(intent: Intent?): PlayRequest? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra(EXTRA_PLAY_REQUEST, PlayRequest::class.java)
        } else {
            intent.getSerializableExtra(EXTRA_PLAY_REQUEST) as? PlayRequest
        }
    }

    @Suppress("DEPRECATION")
    private fun extractQueueRequest(intent: Intent?): QueueRequest? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra(EXTRA_QUEUE_REQUEST, QueueRequest::class.java)
        } else {
            intent.getSerializableExtra(EXTRA_QUEUE_REQUEST) as? QueueRequest
        }
    }

    private fun syncQueueState() {
        PlaybackState.queueItems = queue.toList()
        PlaybackState.queueIndex = queueIndex
        if (queueIndex in queue.indices) {
            PlaybackState.lastRequest = queue[queueIndex]
            PlaybackState.currentTitle = queue[queueIndex].title
        }
        PlaybackState.notifyChanged()
    }

    private fun showOverlayBanner(title: String) {
        val prefix = if (queue.size > 1) "[${queueIndex + 1}/${queue.size}] " else ""
        val stepSec = WatchHistoryStore.getSeekStepSec(this)
        tvOverlayTitle.text = "$prefix$title"
        tvOverlayHint.text = if (queue.size > 1) {
            "▲ Oynatıcı Ayarları / Kuyruk (${queueIndex + 1}/${queue.size})  ·  ◀ / ▶ ±${stepSec} sn"
        } else {
            "▲ Oynatıcı Ayarları (Kalite, Oran, Hız, Altyazı)  ·  ◀ / ▶ ±${stepSec} sn"
        }
        overlayHeader.animate().cancel()
        overlayHeader.alpha = 1f
        overlayHeader.animate().alpha(0f).setStartDelay(5000).setDuration(600).start()
    }

    @OptIn(UnstableApi::class)
    private fun startPlayback(request: PlayRequest) {
        releasePlayer(saveHistory = false)
        currentRequest = request
        ticksSinceHistorySave = 0
        PlaybackState.playbackEnded = false
        showOverlayBanner(request.title)

        val userAgent = request.headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

        val extraHeaders = hashMapOf<String, String>()
        for ((k, v) in request.headers) {
            if (!k.equals("User-Agent", ignoreCase = true)) {
                extraHeaders[k] = v
            }
        }
        if (extraHeaders.keys.none { it.equals("Referer", ignoreCase = true) }) {
            val streamUri = Uri.parse(request.url)
            val fallbackOrigin = if (!streamUri.scheme.isNullOrBlank() && !streamUri.host.isNullOrBlank()) {
                "${streamUri.scheme}://${streamUri.host}"
            } else {
                ""
            }
            if (fallbackOrigin.isNotBlank()) {
                extraHeaders["Referer"] = "$fallbackOrigin/"
            } else if (request.pageUrl.isNotBlank()) {
                extraHeaders["Referer"] = request.pageUrl
            }
        }
        if (extraHeaders.keys.none { it.equals("Origin", ignoreCase = true) }) {
            val refVal = extraHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            val refUri = if (!refVal.isNullOrBlank()) Uri.parse(refVal) else Uri.parse(request.url)
            if (!refUri.scheme.isNullOrBlank() && !refUri.host.isNullOrBlank()) {
                extraHeaders["Origin"] = "${refUri.scheme}://${refUri.host}"
            }
        }
        if (extraHeaders.keys.none { it.equals("Accept", ignoreCase = true) }) {
            extraHeaders["Accept"] = "*/*"
        }
        if (extraHeaders.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            extraHeaders["Accept-Language"] = "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7"
        }
        Log.i("TVHandoff", "Playing [${queueIndex + 1}/${queue.size}] kind=${request.kind} url=${request.url}")

        val okHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        val httpDataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(extraHeaders)

        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpDataSourceFactory)

        val selector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setForceHighestSupportedBitrate(true)
                .setPreferredAudioLanguages("tr", "tur", "tr-TR", "tr_TR")
                .setPreferredTextLanguages("tr", "tur", "tr-TR", "tr_TR")
                .build()
        }
        trackSelector = selector

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(selector)
            .build()

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(request.url))

        val lowerUrl = request.url.lowercase()
        when {
            request.kind.equals("HLS", ignoreCase = true) || lowerUrl.contains(".m3u8") -> {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            request.kind.equals("DASH", ignoreCase = true) || lowerUrl.contains(".mpd") -> {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
        }

        if (request.subtitles.isNotEmpty()) {
            val subtitleConfigs = request.subtitles.map { sub ->
                val mime = if (sub.url.lowercase().contains(".srt")) {
                    MimeTypes.APPLICATION_SUBRIP
                } else {
                    MimeTypes.TEXT_VTT
                }
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                    .setMimeType(mime)
                    .setLanguage(sub.lang)
                    .setLabel(sub.label)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            }
            mediaItemBuilder.setSubtitleConfigurations(subtitleConfigs)
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val httpErr = error.cause as? HttpDataSource.InvalidResponseCodeException
                if (httpErr != null) {
                    val bodyPreview = runCatching {
                        String(httpErr.responseBody, Charsets.UTF_8).replace("\n", " ").take(240)
                    }.getOrDefault("")
                    Log.e(
                        "TVHandoff",
                        "HTTP ${httpErr.responseCode} on ${httpErr.dataSpec.uri} | body=$bodyPreview",
                        error
                    )
                } else {
                    Log.e("TVHandoff", "Playback error for ${request.url}: ${error.errorCodeName}", error)
                }
                val toastMsg = if (httpErr?.responseCode == 403) {
                    "Site engeli (HTTP 403) — TV Tarayıcısında Aç'ı deneyin"
                } else {
                    "Oynatma hatası: ${error.errorCodeName}"
                }
                Toast.makeText(this@PlayerActivity, toastMsg, Toast.LENGTH_LONG).show()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                PlaybackState.isPlaying = playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING
                cachedPaused = !exoPlayer.isPlaying
                if (playbackState == Player.STATE_ENDED) {
                    saveCurrentProgressToHistory()
                    if (queueIndex + 1 < queue.size) {
                        playNextInQueue(auto = true)
                    } else {
                        PlaybackState.playbackEnded = true
                        tvOverlayTitle.text = "Bölüm bitti"
                        tvOverlayHint.text = "PC'de Oto-Sonraki Bölüm açıksa sıradaki bölüm otomatik yüklenecek"
                        overlayHeader.animate().cancel()
                        overlayHeader.alpha = 1f
                    }
                }
                PlaybackState.notifyChanged()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                cachedPaused = !isPlaying
                if (!isPlaying) {
                    saveCurrentProgressToHistory()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                var videoInfo = "none"
                var audioInfo = "none"
                for (group in tracks.groups) {
                    if (!group.isSelected) continue
                    for (i in 0 until group.length) {
                        if (!group.isTrackSelected(i)) continue
                        val fmt = group.getTrackFormat(i)
                        if (group.type == C.TRACK_TYPE_VIDEO) {
                            videoInfo = "${fmt.width}x${fmt.height}@${fmt.frameRate.toInt()}fps"
                        } else if (group.type == C.TRACK_TYPE_AUDIO) {
                            audioInfo = "${fmt.language ?: "und"} (${fmt.label ?: ""})".trim()
                        }
                    }
                }
                Log.i("TVHandoff", "Selected tracks -> video=$videoInfo audio=$audioInfo")
            }
        })

        player = exoPlayer
        playerView.player = exoPlayer
        applySavedSubtitleAppearance()
        applySavedResizeMode()
        exoPlayer.playbackParameters = PlaybackParameters(currentPlaybackSpeed)
        exoPlayer.repeatMode = if (currentRepeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF

        cachedPositionSec = request.positionSec
        cachedDurationSec = 0L
        cachedPaused = false
        PlaybackState.activeController = this
        PlaybackState.isPlaying = true
        PlaybackState.lastRequest = request
        PlaybackState.currentTitle = request.title
        syncQueueState()

        WatchHistoryStore.saveOrUpdate(this, request, request.positionSec, 0L)

        exoPlayer.setMediaItem(mediaItemBuilder.build())
        if (request.positionSec > 0L) {
            exoPlayer.seekTo(request.positionSec * 1000L)
        }
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
        mainHandler.removeCallbacks(progressUpdater)
        mainHandler.post(progressUpdater)
    }

    private fun playNextInQueue(auto: Boolean = false) {
        if (queueIndex + 1 >= queue.size) {
            if (!auto) {
                Toast.makeText(this, "Kuyrukta başka bölüm yok", Toast.LENGTH_SHORT).show()
            }
            return
        }
        saveCurrentProgressToHistory()
        queueIndex++
        syncQueueState()
        val next = queue[queueIndex]
        Toast.makeText(
            this,
            "Sonraki bölüm (${queueIndex + 1}/${queue.size}): ${next.title}",
            Toast.LENGTH_SHORT
        ).show()
        startPlayback(next)
    }

    private fun playPrevInQueue() {
        if (queueIndex <= 0) {
            player?.seekTo(0L)
            return
        }
        saveCurrentProgressToHistory()
        queueIndex--
        syncQueueState()
        val prev = queue[queueIndex]
        Toast.makeText(
            this,
            "Önceki bölüm (${queueIndex + 1}/${queue.size}): ${prev.title}",
            Toast.LENGTH_SHORT
        ).show()
        startPlayback(prev)
    }

    private fun jumpToQueueIndex(targetIndex: Int) {
        if (targetIndex !in queue.indices) return
        saveCurrentProgressToHistory()
        queueIndex = targetIndex
        syncQueueState()
        startPlayback(queue[queueIndex])
    }

    override fun appendQueue(items: List<PlayRequest>) {
        if (items.isEmpty()) return
        queue.addAll(items)
        syncQueueState()
        showOverlayBanner(currentRequest?.title ?: "Video")
    }

    override fun clearQueue() {
        val cur = currentRequest
        queue.clear()
        if (cur != null && player != null) {
            queue.add(cur)
            queueIndex = 0
            syncQueueState()
            showOverlayBanner(cur.title)
        } else {
            queueIndex = 0
            PlaybackState.queueItems = emptyList()
            PlaybackState.queueIndex = 0
            PlaybackState.lastRequest = null
            PlaybackState.currentTitle = ""
            PlaybackState.playbackEnded = false
            PlaybackState.notifyChanged()
        }
    }

    override fun onRemoteControl(action: String, positionSec: Long) {
        val p = player ?: return
        when (action) {
            "toggle" -> {
                if (p.isPlaying) p.pause() else p.play()
            }
            "pause" -> p.pause()
            "play" -> p.play()
            "seek" -> p.seekTo(positionSec.coerceAtLeast(0L) * 1000L)
            "next" -> playNextInQueue(auto = false)
            "prev" -> playPrevInQueue()
            "stop" -> {
                PlaybackState.playbackEnded = false
                finish()
            }
        }
    }

    override fun getPositionSec(): Long = cachedPositionSec

    override fun getDurationSec(): Long = cachedDurationSec

    override fun isPaused(): Boolean = cachedPaused

    // --- TV Kumandası Gelişmiş Oynatıcı Ayarları Menüleri ---

    private fun showPlayerOptionsMenu() {
        val resizeLabels = arrayOf("Sığdır", "Doldur/Kırp", "Esnet", "Genişlik", "Yükseklik")
        val resizeName = resizeLabels.getOrElse(WatchHistoryStore.getResizeMode(this)) { "Sığdır" }
        val speedName = if (currentPlaybackSpeed == 1.0f) "1.0x" else "${currentPlaybackSpeed}x"
        val stepSec = WatchHistoryStore.getSeekStepSec(this)
        val repeatText = if (currentRepeatOne) "Açık" else "Kapalı"

        val actions = mutableListOf<Pair<String, () -> Unit>>(
            "🎬 Video Kalitesi / Çözünürlük" to { showVideoQualityPicker() },
            "📐 Ekran Oranı: $resizeName" to { showResizeModePicker() },
            "⏩ Oynatma Hızı: $speedName" to { showPlaybackSpeedPicker() },
            "🔊 Ses Dili Seç" to { showAudioTrackPicker() },
            "💬 Altyazı Seç" to { showSubtitleTrackPicker() },
            "🎨 Altyazı Boyutu & Stili" to { showSubtitleAppearanceMenu() },
            "⏭ Atlama Süresi: ±${stepSec} sn" to { showSeekStepPicker() },
            "🔁 Tekrar Modu: $repeatText" to { toggleRepeatMode() },
            "📊 Akış & Çözünürlük Bilgisi" to { showStreamInfoDialog() }
        )

        if (queue.size > 1) {
            actions.add("📋 İzleme Kuyruğu (${queueIndex + 1}/${queue.size})" to { showQueuePicker() })
        }

        AlertDialog.Builder(this)
            .setTitle("⚙️ Oynatıcı Ayarları")
            .setItems(actions.map { it.first }.toTypedArray()) { _, which ->
                actions[which].second.invoke()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    @OptIn(UnstableApi::class)
    private fun showVideoQualityPicker() {
        val p = player ?: return
        val selector = trackSelector ?: return

        data class VideoOption(
            val label: String,
            val group: Tracks.Group?,
            val trackIndex: Int,
            val height: Int,
            val bitrate: Int
        )

        val rawOptions = mutableListOf<VideoOption>()
        var hasManualOverride = selector.parameters.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO }

        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val h = fmt.height
                val w = fmt.width
                val fps = if (fmt.frameRate > 0f) " · ${fmt.frameRate.toInt()}fps" else ""
                val mbps = if (fmt.bitrate > 0) String.format(Locale.US, " · %.1f Mbps", fmt.bitrate / 1_000_000.0) else ""
                val tag = when {
                    h >= 2160 -> "4K"
                    h >= 1440 -> "2K"
                    h >= 1080 -> "Full HD"
                    h >= 720 -> "HD"
                    else -> ""
                }
                val selected = group.isTrackSelected(i) && hasManualOverride
                val name = buildString {
                    if (selected) append("✓ ")
                    if (h > 0) append("${h}p") else if (w > 0) append("${w}px") else append("Video")
                    if (tag.isNotBlank()) append(" ($tag)")
                    append(fps)
                    append(mbps)
                }
                rawOptions.add(VideoOption(name, group, i, h, fmt.bitrate))
            }
        }

        rawOptions.sortWith(compareByDescending<VideoOption> { it.height }.thenByDescending { it.bitrate })

        val autoLabel = if (!hasManualOverride) "✓ Otomatik (En Yüksek Kalite)" else "Otomatik (En Yüksek Kalite)"
        val options = mutableListOf(VideoOption(autoLabel, null, -1, Int.MAX_VALUE, Int.MAX_VALUE))
        options.addAll(rawOptions)

        if (rawOptions.isEmpty()) {
            Toast.makeText(this, "Bu akışta tek kalite seviyesi var", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("🎬 Video Kalitesi Seç")
            .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                val opt = options[which]
                if (opt.group == null) {
                    selector.parameters = selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .setForceHighestSupportedBitrate(true)
                        .build()
                    Toast.makeText(this, "Kalite: Otomatik (En Yüksek)", Toast.LENGTH_SHORT).show()
                } else {
                    val override = TrackSelectionOverride(opt.group.mediaTrackGroup, listOf(opt.trackIndex))
                    selector.parameters = selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .addOverride(override)
                        .build()
                    Toast.makeText(this, "Kalite: ${opt.label.removePrefix("✓ ")}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    @OptIn(UnstableApi::class)
    private fun showResizeModePicker() {
        val current = WatchHistoryStore.getResizeMode(this)
        val names = arrayOf(
            "Sığdır (Orijinal Oran)",
            "Doldur / Kırp (Tam Ekran Zoom)",
            "Esnet (Ekrana Yay)",
            "Genişliğe Sığdır",
            "Yüksekliğe Sığdır"
        )
        val labels = names.mapIndexed { idx, n -> if (idx == current) "✓ $n" else n }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("📐 Ekran Oranı / Zoom")
            .setItems(labels) { _, which ->
                WatchHistoryStore.setResizeMode(this, which)
                applySavedResizeMode()
                Toast.makeText(this, "Ekran oranı: ${names[which]}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showPlaybackSpeedPicker() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val labels = speeds.map { sp ->
            val base = if (sp == 1.0f) "1.0x (Normal)" else "${sp}x"
            if (sp == currentPlaybackSpeed) "✓ $base" else base
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("⏩ Oynatma Hızı")
            .setItems(labels) { _, which ->
                currentPlaybackSpeed = speeds[which]
                player?.playbackParameters = PlaybackParameters(currentPlaybackSpeed)
                Toast.makeText(this, "Hız: ${currentPlaybackSpeed}x", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showSeekStepPicker() {
        val steps = intArrayOf(5, 10, 15, 30)
        val current = WatchHistoryStore.getSeekStepSec(this)
        val labels = steps.map { sec ->
            if (sec == current) "✓ ±$sec saniye" else "±$sec saniye"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("⏭ İleri / Geri Atlama Süresi")
            .setItems(labels) { _, which ->
                val chosen = steps[which]
                WatchHistoryStore.setSeekStepSec(this, chosen)
                Toast.makeText(this, "Atlama süresi: ±$chosen sn", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun toggleRepeatMode() {
        currentRepeatOne = !currentRepeatOne
        player?.repeatMode = if (currentRepeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        Toast.makeText(
            this,
            if (currentRepeatOne) "Tekrar modu açıldı" else "Tekrar modu kapatıldı",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showStreamInfoDialog() {
        val p = player
        val req = currentRequest
        var videoLine = "Bilinmiyor"
        var audioLine = "Bilinmiyor"

        if (p != null) {
            for (group in p.currentTracks.groups) {
                if (!group.isSelected) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSelected(i)) continue
                    val fmt = group.getTrackFormat(i)
                    if (group.type == C.TRACK_TYPE_VIDEO) {
                        val fps = if (fmt.frameRate > 0f) " @ ${fmt.frameRate.toInt()} fps" else ""
                        val mbps = if (fmt.bitrate > 0) String.format(Locale.US, " · %.1f Mbps", fmt.bitrate / 1_000_000.0) else ""
                        val codec = fmt.sampleMimeType?.substringAfter("/")?.uppercase() ?: ""
                        videoLine = "${fmt.width}x${fmt.height}$fps$mbps ${if (codec.isNotBlank()) "($codec)" else ""}".trim()
                    } else if (group.type == C.TRACK_TYPE_AUDIO) {
                        val lang = formatLanguageName(fmt.language)
                        val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        val codec = fmt.sampleMimeType?.substringAfter("/")?.uppercase() ?: ""
                        audioLine = "$lang $ch ${if (codec.isNotBlank()) "($codec)" else ""}".trim()
                    }
                }
            }
        }

        val info = buildString {
            append("Başlık: ${req?.title ?: "-"}\n")
            append("Tür: ${req?.kind?.ifBlank { "Otomatik" } ?: "-"}\n")
            append("Video: $videoLine\n")
            append("Ses: $audioLine\n")
            append("Hız: ${currentPlaybackSpeed}x\n")
            if (queue.size > 1) {
                append("Kuyruk: ${queueIndex + 1} / ${queue.size}\n")
            }
            append("\nAkış URL:\n${req?.url?.take(180) ?: "-"}")
        }

        AlertDialog.Builder(this)
            .setTitle("📊 Akış & Çözünürlük Bilgisi")
            .setMessage(info)
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun showSubtitleAppearanceMenu() {
        val options = arrayOf("🔤 Altyazı Boyutu", "🎨 Altyazı Rengi & Arka Planı")
        AlertDialog.Builder(this)
            .setTitle("🎨 Altyazı Görünümü")
            .setItems(options) { _, which ->
                if (which == 0) showSubtitleSizePicker() else showSubtitleStylePicker()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showSubtitleStylePicker() {
        val current = WatchHistoryStore.getSubtitleStyleMode(this)
        val names = arrayOf(
            "Varsayılan (Beyaz + Koyu Kutu)",
            "Sarı Metin + Siyah Kenarlık",
            "Beyaz Metin + Siyah Kenarlık (Kutusuz)",
            "Yüksek Kontrast (Sarı + Siyah Kutu)"
        )
        val labels = names.mapIndexed { idx, n -> if (idx == current) "✓ $n" else n }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("🎨 Altyazı Stili")
            .setItems(labels) { _, which ->
                WatchHistoryStore.setSubtitleStyleMode(this, which)
                applySavedSubtitleAppearance()
                Toast.makeText(this, "Altyazı stili güncellendi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    @OptIn(UnstableApi::class)
    private fun showAudioTrackPicker() {
        val p = player ?: return
        val selector = trackSelector ?: return

        data class AudioOption(val label: String, val group: Tracks.Group, val trackIndex: Int, val selected: Boolean)

        val options = mutableListOf<AudioOption>()
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val lang = formatLanguageName(fmt.language)
                val extra = fmt.label?.takeIf { it.isNotBlank() && !it.equals(lang, true) }
                val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                val selected = group.isTrackSelected(i)
                val label = buildString {
                    if (selected) append("✓ ")
                    append(lang)
                    if (!extra.isNullOrBlank()) append(" · $extra")
                    if (ch.isNotBlank()) append(" ($ch)")
                }
                options.add(AudioOption(label, group, i, selected))
            }
        }

        if (options.isEmpty()) {
            Toast.makeText(this, "Seçilebilir ses kanalı bulunamadı", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("🔊 Ses Dili Seç")
            .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                val opt = options[which]
                val override = TrackSelectionOverride(opt.group.mediaTrackGroup, listOf(opt.trackIndex))
                selector.parameters = selector.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .addOverride(override)
                    .build()
                Toast.makeText(this, "Ses: ${opt.label.removePrefix("✓ ")}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    @OptIn(UnstableApi::class)
    private fun showSubtitleTrackPicker() {
        val p = player ?: return
        val selector = trackSelector ?: return

        data class SubOption(val label: String, val group: Tracks.Group?, val trackIndex: Int, val selected: Boolean)

        val options = mutableListOf<SubOption>()
        var anySelected = false

        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val lang = formatLanguageName(fmt.language)
                val extra = fmt.label?.takeIf { it.isNotBlank() && !it.equals(lang, true) }
                val selected = group.isTrackSelected(i)
                if (selected) anySelected = true
                val label = buildString {
                    if (selected) append("✓ ")
                    append(lang)
                    if (!extra.isNullOrBlank()) append(" · $extra")
                }
                options.add(SubOption(label, group, i, selected))
            }
        }

        val offLabel = if (!anySelected) "✓ Altyazı Kapalı" else "Altyazı Kapalı"
        options.add(0, SubOption(offLabel, null, -1, !anySelected))

        AlertDialog.Builder(this)
            .setTitle("💬 Altyazı Seç")
            .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                val opt = options[which]
                if (opt.group == null) {
                    selector.parameters = selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    Toast.makeText(this, "Altyazı kapatıldı", Toast.LENGTH_SHORT).show()
                } else {
                    val override = TrackSelectionOverride(opt.group.mediaTrackGroup, listOf(opt.trackIndex))
                    selector.parameters = selector.buildUponParameters()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .addOverride(override)
                        .build()
                    Toast.makeText(this, "Altyazı: ${opt.label.removePrefix("✓ ")}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showSubtitleSizePicker() {
        val current = WatchHistoryStore.getSubtitleSizeMode(this)
        val labels = arrayOf("Küçük", "Normal", "Büyük", "Çok Büyük")
            .mapIndexed { idx, name -> if (idx == current) "✓ $name" else name }
            .toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("🔤 Altyazı Boyutu")
            .setItems(labels) { _, which ->
                WatchHistoryStore.setSubtitleSizeMode(this, which)
                applySavedSubtitleAppearance()
                Toast.makeText(this, "Altyazı boyutu güncellendi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showQueuePicker() {
        if (queue.isEmpty()) return
        val labels = queue.mapIndexed { idx, item ->
            val mark = if (idx == queueIndex) "▶ " else "${idx + 1}. "
            "$mark${item.title}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("📋 İzleme Kuyruğu (${queueIndex + 1}/${queue.size})")
            .setItems(labels) { _, which ->
                jumpToQueueIndex(which)
            }
            .setNeutralButton("🗑 Kuyruğu Temizle") { _, _ ->
                clearQueue()
                Toast.makeText(this, "Kuyruk temizlendi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    @OptIn(UnstableApi::class)
    private fun applySavedResizeMode() {
        playerView.resizeMode = when (WatchHistoryStore.getResizeMode(this)) {
            1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
            4 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    @OptIn(UnstableApi::class)
    private fun applySavedSubtitleAppearance() {
        val subView = playerView.subtitleView ?: return
        val fraction = when (WatchHistoryStore.getSubtitleSizeMode(this)) {
            0 -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 0.8f
            2 -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.25f
            3 -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.55f
            else -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
        }
        subView.setFractionalTextSize(fraction)

        val style = when (WatchHistoryStore.getSubtitleStyleMode(this)) {
            1 -> CaptionStyleCompat(
                Color.parseColor("#FDE047"),
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                Typeface.DEFAULT_BOLD
            )
            2 -> CaptionStyleCompat(
                Color.WHITE,
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                Typeface.DEFAULT_BOLD
            )
            3 -> CaptionStyleCompat(
                Color.parseColor("#FDE047"),
                Color.parseColor("#CC000000"),
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                Color.BLACK,
                Typeface.DEFAULT_BOLD
            )
            else -> CaptionStyleCompat(
                Color.WHITE,
                Color.parseColor("#99000000"),
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_NONE,
                Color.BLACK,
                Typeface.DEFAULT
            )
        }
        subView.setStyle(style)
    }

    private fun formatLanguageName(code: String?): String {
        if (code.isNullOrBlank() || code.equals("und", ignoreCase = true)) return "Varsayılan"
        return try {
            val loc = Locale.forLanguageTag(code)
            loc.getDisplayLanguage(Locale("tr")).replaceFirstChar { it.uppercase() }.ifBlank { code.uppercase() }
        } catch (_: Exception) {
            code.uppercase()
        }
    }

    private fun saveCurrentProgressToHistory() {
        val req = currentRequest ?: return
        val pos = player?.currentPosition?.coerceAtLeast(0L)?.div(1000L) ?: cachedPositionSec
        val dur = player?.duration?.takeIf { it > 0L }?.div(1000L) ?: cachedDurationSec
        WatchHistoryStore.saveOrUpdate(this, req, pos, dur)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val p = player
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_INFO -> {
                    showPlayerOptionsMenu()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (p != null && !playerView.isControllerFullyVisible) {
                        showPlayerOptionsMenu()
                        return true
                    }
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    playNextInQueue(auto = false)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    playPrevInQueue()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (p != null && !playerView.isControllerFullyVisible) {
                        if (p.isPlaying) p.pause() else p.play()
                        playerView.showController()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (p != null && !playerView.isControllerFullyVisible) {
                        val stepMs = WatchHistoryStore.getSeekStepSec(this) * 1000L
                        p.seekTo((p.currentPosition + stepMs).coerceAtMost(p.duration.coerceAtLeast(0L)))
                        playerView.showController()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (p != null && !playerView.isControllerFullyVisible) {
                        val stepMs = WatchHistoryStore.getSeekStepSec(this) * 1000L
                        p.seekTo((p.currentPosition - stepMs).coerceAtLeast(0L))
                        playerView.showController()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun releasePlayer(saveHistory: Boolean = true) {
        if (saveHistory) {
            saveCurrentProgressToHistory()
        }
        mainHandler.removeCallbacks(progressUpdater)
        PlaybackState.activeController = null
        PlaybackState.isPlaying = false
        cachedPositionSec = 0L
        cachedDurationSec = 0L
        cachedPaused = false
        PlaybackState.notifyChanged()
        player?.release()
        player = null
        trackSelector = null
    }

    override fun onStop() {
        super.onStop()
        saveCurrentProgressToHistory()
        if (isFinishing) {
            releasePlayer(saveHistory = false)
        }
    }

    override fun onDestroy() {
        releasePlayer(saveHistory = true)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PLAY_REQUEST = "extra_play_request"
        const val EXTRA_QUEUE_REQUEST = "extra_queue_request"
    }
}
