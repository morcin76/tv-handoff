package com.tvhandoff

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat

class HandoffService : Service() {

    private var server: HandoffServer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        startServer()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startServer()
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startServer() {
        if (server != null) return
        server = HandoffServer(
            port = 8765,
            onPlay = { request ->
                mainHandler.post { handlePlayRequest(request) }
            },
            onQueue = { queueRequest ->
                mainHandler.post { handleQueueRequest(queueRequest) }
            },
            onControl = { action, positionSec ->
                mainHandler.post {
                    if (action == "clear_queue") {
                        PlaybackState.clearQueueAll()
                        Toast.makeText(this, "TV kuyruğu temizlendi", Toast.LENGTH_SHORT).show()
                    } else {
                        PlaybackState.activeController?.onRemoteControl(action, positionSec)
                    }
                }
            },
            onOpenUrl = { url ->
                mainHandler.post { openInTvBrowser(url) }
            }
        ).also { it.start() }
    }

    private fun handlePlayRequest(request: PlayRequest) {
        PlaybackState.lastRequest = request
        PlaybackState.currentTitle = request.title
        PlaybackState.playbackEnded = false
        PlaybackState.queueItems = listOf(request)
        PlaybackState.queueIndex = 0
        PlaybackState.notifyChanged()

        if (request.isYouTube || isYouTubeUrl(request.url)) {
            if (openInYouTubeApp(request.url, request.positionSec)) {
                return
            }
        }

        val playerIntent = Intent(this, PlayerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(PlayerActivity.EXTRA_PLAY_REQUEST, request)
        }
        startActivity(playerIntent)
    }

    private fun handleQueueRequest(queueRequest: QueueRequest) {
        if (queueRequest.items.isEmpty()) return

        if (queueRequest.append) {
            val ctrl = PlaybackState.activeController
            if (ctrl != null) {
                ctrl.appendQueue(queueRequest.items)
                Toast.makeText(
                    this,
                    "Kuyruğa ${queueRequest.items.size} bölüm eklendi",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
        }

        val startIdx = queueRequest.startIndex.coerceIn(0, queueRequest.items.size - 1)
        val first = queueRequest.items[startIdx]
        PlaybackState.lastRequest = first
        PlaybackState.currentTitle = first.title
        PlaybackState.playbackEnded = false
        PlaybackState.queueItems = queueRequest.items.toList()
        PlaybackState.queueIndex = startIdx
        PlaybackState.notifyChanged()

        val playerIntent = Intent(this, PlayerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(PlayerActivity.EXTRA_QUEUE_REQUEST, queueRequest)
        }
        startActivity(playerIntent)
    }

    private fun openInTvBrowser(rawUrl: String) {
        val uri = Uri.parse(rawUrl)
        val preferredBrowsers = listOf(
            "com.yandex.browser.tv",
            "com.tcl.browser",
            "com.phlox.tvwebbrowser",
            "com.android.chrome",
            "org.mozilla.tv.firefox"
        )

        for (pkg in preferredBrowsers) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }

        // Bilinen tarayıcılar yoksa sistemdeki ilk gerçek tarayıcıda aç (stub hariç)
        val generic = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val candidates = packageManager.queryIntentActivities(generic, 0)
            .filter { it.activityInfo?.packageName != "com.android.tv.frameworkpackagestubs" }
        val firstPkg = candidates.firstOrNull()?.activityInfo?.packageName
        if (!firstPkg.isNullOrBlank()) {
            try {
                generic.setPackage(firstPkg)
                startActivity(generic)
                return
            } catch (_: Exception) {
            }
        }

        Toast.makeText(this, "TV'de uygun tarayıcı bulunamadı.", Toast.LENGTH_LONG).show()
    }

    private fun openInYouTubeApp(rawUrl: String, positionSec: Long): Boolean {
        val targetUri = buildYouTubeUriWithTimestamp(rawUrl, positionSec)
        val preferredPackages = listOf(
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta",
            "com.liskovsoft.smarttubetv",
            "com.google.android.youtube.tv",
            "com.google.android.youtube"
        )

        for (pkg in preferredPackages) {
            val intent = Intent(Intent.ACTION_VIEW, targetUri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(packageManager) != null) {
                try {
                    startActivity(intent)
                    return true
                } catch (_: Exception) {
                }
            }
        }

        // Herhangi bir tarayıcı/YouTube handler varsa dene
        val fallback = Intent(Intent.ACTION_VIEW, targetUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            startActivity(fallback)
            true
        } catch (_: Exception) {
            Toast.makeText(this, "TV'de YouTube veya SmartTube uygulaması bulunamadı.", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun buildYouTubeUriWithTimestamp(rawUrl: String, positionSec: Long): Uri {
        val uri = Uri.parse(rawUrl)
        if (positionSec <= 0L) return uri
        val builder = uri.buildUpon()
        // Mevcut t parametresi yoksa ekle
        if (uri.getQueryParameter("t") == null) {
            builder.appendQueryParameter("t", "${positionSec}s")
        }
        return builder.build()
    }

    private fun isYouTubeUrl(url: String): Boolean {
        return url.contains("youtube.com/", ignoreCase = true) ||
            url.contains("youtu.be/", ignoreCase = true)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TV Handoff Alıcı",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "PC'den gönderilen videoları yerel ağda dinler."
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("TV Handoff Aktif")
            .setContentText("Dinleniyor: ${PlaybackState.getLocalIpAddress()}:8765")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "tv_handoff_server"
        private const val NOTIFICATION_ID = 1001
    }
}
