package com.tvhandoff

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvAddress: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvLastPlayed: TextView
    private lateinit var btnReplayLast: Button
    private lateinit var btnVersionBadge: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvAddress = findViewById(R.id.tvAddress)
        tvStatus = findViewById(R.id.tvStatus)
        tvLastPlayed = findViewById(R.id.tvLastPlayed)
        btnReplayLast = findViewById(R.id.btnReplayLast)
        btnVersionBadge = findViewById(R.id.btnVersionBadge)

        btnVersionBadge.text = "v${AppVersion.VERSION} · 📜"
        btnVersionBadge.setOnClickListener { showChangelogDialog() }

        btnReplayLast.setOnClickListener {
            val req = PlaybackState.lastRequest ?: return@setOnClickListener
            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_PLAY_REQUEST, req)
            }
            startActivity(intent)
        }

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

        val last = PlaybackState.lastRequest
        if (last != null) {
            tvLastPlayed.text = "Son gönderilen: ${last.title}"
            btnReplayLast.text = "▶ Son Videoyu Tekrar Aç"
            btnReplayLast.visibility = View.VISIBLE
        } else {
            tvLastPlayed.text = "Henüz video gönderilmedi"
            btnReplayLast.visibility = View.GONE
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
