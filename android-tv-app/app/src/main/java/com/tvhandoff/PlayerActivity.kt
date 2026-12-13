package com.tvhandoff

import android.content.Intent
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
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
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

        applySavedSubtitleSize()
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
        tvOverlayTitle.text = "$prefix$title"
        tvOverlayHint.text = if (queue.size > 1) {
            "▲ Ses / Altyazı / Kuyruk (${queueIndex + 1}/${queue.size})  ·  ◀ / ▶ ±10 sn"
        } else {
            "▲ Ses / Altyazı Menüsü  ·  ◀ / ▶ ±10 sn"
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
        applySavedSubtitleSize()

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

    // --- TV Kumandası Ses / Altyazı / Kuyruk Menüleri ---

    private fun showPlayerOptionsMenu() {
        val items = mutableListOf(
            "🔊 Ses Dili Seç",
            "💬 Altyazı Seç",
            "🔤 Altyazı Boyutu"
        )
        if (queue.size > 1) {
            items.add("📋 İzleme Kuyruğu (${queueIndex + 1}/${queue.size})")
        }

        AlertDialog.Builder(this)
            .setTitle("Oynatıcı Ayarları")
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> showAudioTrackPicker()
                    1 -> showSubtitleTrackPicker()
                    2 -> showSubtitleSizePicker()
                    3 -> showQueuePicker()
                }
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
                applySavedSubtitleSize()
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
            .setNegativeButton("Kapat", null)
            .show()
    }

    @OptIn(UnstableApi::class)
    private fun applySavedSubtitleSize() {
        val subView = playerView.subtitleView ?: return
        val fraction = when (WatchHistoryStore.getSubtitleSizeMode(this)) {
            0 -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 0.8f
            2 -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.25f
            3 -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.55f
            else -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
        }
        subView.setFractionalTextSize(fraction)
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
                        p.seekTo((p.currentPosition + 10_000L).coerceAtMost(p.duration.coerceAtLeast(0L)))
                        playerView.showController()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (p != null && !playerView.isControllerFullyVisible) {
                        p.seekTo((p.currentPosition - 10_000L).coerceAtLeast(0L))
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
