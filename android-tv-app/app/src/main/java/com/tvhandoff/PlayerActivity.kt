package com.tvhandoff

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class PlayerActivity : AppCompatActivity(), PlayerController {

    private lateinit var playerView: PlayerView
    private lateinit var tvOverlayTitle: TextView
    private var player: ExoPlayer? = null
    private var currentRequest: PlayRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())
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
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        tvOverlayTitle = findViewById(R.id.tvOverlayTitle)

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val request = extractPlayRequest(intent)
        if (request == null) {
            finish()
            return
        }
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

    @OptIn(UnstableApi::class)
    private fun startPlayback(request: PlayRequest) {
        releasePlayer()
        currentRequest = request
        tvOverlayTitle.text = request.title
        tvOverlayTitle.alpha = 1f
        tvOverlayTitle.animate().alpha(0f).setStartDelay(4500).setDuration(600).start()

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
        Log.i("TVHandoff", "Playing kind=${request.kind} url=${request.url} headers=${extraHeaders.keys} referer=${extraHeaders.entries.firstOrNull { it.key.equals("Referer", true) }?.value}")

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

        val trackSelector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setForceHighestSupportedBitrate(true)
                .setPreferredAudioLanguages("tr", "tur", "tr-TR", "tr_TR")
                .setPreferredTextLanguages("tr", "tur", "tr-TR", "tr_TR")
                .build()
        }

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .build()

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(request.url))

        // Medya türüne veya uzantıya göre MIME tipi ipucu (uzantısız .php HLS akışları dahil)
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
                Toast.makeText(
                    this@PlayerActivity,
                    toastMsg,
                    Toast.LENGTH_LONG
                ).show()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                PlaybackState.isPlaying = playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING
                cachedPaused = !exoPlayer.isPlaying
                PlaybackState.notifyChanged()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                cachedPaused = !isPlaying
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
        cachedPositionSec = request.positionSec
        cachedDurationSec = 0L
        cachedPaused = false
        PlaybackState.activeController = this
        PlaybackState.isPlaying = true
        PlaybackState.currentTitle = request.title
        PlaybackState.notifyChanged()

        exoPlayer.setMediaItem(mediaItemBuilder.build())
        if (request.positionSec > 0L) {
            exoPlayer.seekTo(request.positionSec * 1000L)
        }
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
        mainHandler.removeCallbacks(progressUpdater)
        mainHandler.post(progressUpdater)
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
            "stop" -> finish()
        }
    }

    override fun getPositionSec(): Long = cachedPositionSec

    override fun getDurationSec(): Long = cachedDurationSec

    override fun isPaused(): Boolean = cachedPaused

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val p = player
            when (event.keyCode) {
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

    private fun releasePlayer() {
        mainHandler.removeCallbacks(progressUpdater)
        PlaybackState.activeController = null
        PlaybackState.isPlaying = false
        cachedPositionSec = 0L
        cachedDurationSec = 0L
        cachedPaused = false
        PlaybackState.notifyChanged()
        player?.release()
        player = null
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) {
            releasePlayer()
        }
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PLAY_REQUEST = "extra_play_request"
    }
}
