package com.tvhandoff

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvAddress: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvLastPlayed: TextView
    private lateinit var btnReplayLast: Button
    private lateinit var btnHistory: Button
    private lateinit var btnVersionBadge: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvAddress = findViewById(R.id.tvAddress)
        tvStatus = findViewById(R.id.tvStatus)
        tvLastPlayed = findViewById(R.id.tvLastPlayed)
        btnReplayLast = findViewById(R.id.btnReplayLast)
        btnHistory = findViewById(R.id.btnHistory)
        btnVersionBadge = findViewById(R.id.btnVersionBadge)

        btnVersionBadge.text = "v${AppVersion.VERSION} · 📜"
        btnVersionBadge.setOnClickListener { showChangelogDialog() }

        btnReplayLast.setOnClickListener {
            val queue = PlaybackState.queueItems
            if (queue.size > 1) {
                val qReq = QueueRequest(
                    items = ArrayList(queue),
                    startIndex = PlaybackState.queueIndex.coerceIn(0, queue.size - 1),
                    append = false
                )
                val intent = Intent(this, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_QUEUE_REQUEST, qReq)
                }
                startActivity(intent)
                return@setOnClickListener
            }

            val req = PlaybackState.lastRequest ?: return@setOnClickListener
            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_PLAY_REQUEST, req)
            }
            startActivity(intent)
        }

        btnHistory.setOnClickListener { showHistoryDialog() }

        startHandoffService()
        updateUi()
    }

    override fun onResume() {
        super.onResume()
        PlaybackState.statusListener = { runOnUiThread { updateUi() } }
        updateUi()
    }

    override fun onPause() {
        PlaybackState.statusListener = null
        super.onPause()
    }

    private fun startHandoffService() {
        val intent = Intent(this, HandoffService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun updateUi() {
        val ip = PlaybackState.getLocalIpAddress()
        tvAddress.text = "$ip:${PlaybackState.serverPort}"

        if (PlaybackState.serverRunning) {
            tvStatus.text = "● Dinleniyor · Chrome eklentisinden video bekleniyor"
            tvStatus.setTextColor(0xFF10B981.toInt())
        } else {
            tvStatus.text = "● Sunucu başlatılıyor..."
            tvStatus.setTextColor(0xFFF59E0B.toInt())
        }

        val queue = PlaybackState.queueItems
        val last = PlaybackState.lastRequest
        if (queue.size > 1) {
            val idx = PlaybackState.queueIndex.coerceIn(0, queue.size - 1)
            tvLastPlayed.text = "Aktif kuyruk (${idx + 1}/${queue.size}): ${queue[idx].title}"
            btnReplayLast.text = "▶ Kuyruğa Devam Et (${idx + 1}/${queue.size})"
            btnReplayLast.visibility = View.VISIBLE
        } else if (last != null) {
            tvLastPlayed.text = "Son gönderilen: ${last.title}"
            btnReplayLast.text = "▶ Son Videoyu Tekrar Aç"
            btnReplayLast.visibility = View.VISIBLE
        } else {
            tvLastPlayed.text = "Henüz video gönderilmedi"
            btnReplayLast.visibility = View.GONE
        }

        val history = WatchHistoryStore.getAll(this)
        if (history.isNotEmpty()) {
            btnHistory.text = "🕒 İzleme Geçmişi (${history.size})"
            btnHistory.visibility = View.VISIBLE
        } else {
            btnHistory.visibility = View.GONE
        }
    }

    private fun showHistoryDialog() {
        val history = WatchHistoryStore.getAll(this)
        if (history.isEmpty()) {
            Toast.makeText(this, "İzleme geçmişi boş", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = history.map { entry ->
            val pos = formatTime(entry.positionSec)
            val dur = if (entry.durationSec > 0L) " / ${formatTime(entry.durationSec)}" else ""
            "${entry.request.title}\n   ⏱ $pos$dur"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("🕒 İzleme Geçmişi (Kaldığın Yerden Devam)")
            .setItems(labels) { _, which ->
                val chosen = history[which].toResumeRequest()
                PlaybackState.lastRequest = chosen
                PlaybackState.queueItems = listOf(chosen)
                PlaybackState.queueIndex = 0
                val intent = Intent(this, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_PLAY_REQUEST, chosen)
                }
                startActivity(intent)
            }
            .setNeutralButton("Geçmişi Temizle") { _, _ ->
                WatchHistoryStore.clear(this)
                updateUi()
                Toast.makeText(this, "İzleme geçmişi temizlendi", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun formatTime(sec: Long): String {
        val s = sec.coerceAtLeast(0L)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val r = s % 60L
        return if (h > 0L) {
            String.format("%d:%02d:%02d", h, m, r)
        } else {
            String.format("%02d:%02d", m, r)
        }
    }

    private fun showChangelogDialog() {
        val body = buildString {
            for (entry in AppVersion.CHANGELOG) {
                append("v${entry.version} (${entry.date})\n")
                for (item in entry.changes) {
                    append(" • $item\n")
                }
                append("\n")
            }
        }.trim()

        AlertDialog.Builder(this)
            .setTitle("📜 Sürüm Geçmişi — TV Handoff")
            .setMessage(body)
            .setPositiveButton("Kapat", null)
            .show()
    }
}
