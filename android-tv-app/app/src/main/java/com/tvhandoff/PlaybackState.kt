package com.tvhandoff

import java.io.Serializable
import java.net.Inet4Address
import java.net.NetworkInterface

data class SubtitleTrack(
    val url: String,
    val label: String = "Altyazı",
    val lang: String = "tr"
) : Serializable

data class PlayRequest(
    val url: String,
    val pageUrl: String = "",
    val title: String = "Video",
    val kind: String = "",
    val positionSec: Long = 0L,
    val headers: HashMap<String, String> = hashMapOf(),
    val subtitles: ArrayList<SubtitleTrack> = arrayListOf(),
    val isYouTube: Boolean = false
) : Serializable

data class QueueRequest(
    val items: ArrayList<PlayRequest> = arrayListOf(),
    val startIndex: Int = 0,
    val append: Boolean = false
) : Serializable

interface PlayerController {
    fun onRemoteControl(action: String, positionSec: Long)
    fun appendQueue(items: List<PlayRequest>)
    fun clearQueue()
    fun getPositionSec(): Long
    fun getDurationSec(): Long
    fun isPaused(): Boolean
}

object PlaybackState {
    @Volatile var serverRunning: Boolean = false
    @Volatile var serverPort: Int = 8765
    @Volatile var isPlaying: Boolean = false
    @Volatile var playbackEnded: Boolean = false
    @Volatile var currentTitle: String = ""
    @Volatile var lastRequest: PlayRequest? = null
    @Volatile var queueItems: List<PlayRequest> = emptyList()
    @Volatile var queueIndex: Int = 0
    @Volatile var activeController: PlayerController? = null
    @Volatile var statusListener: (() -> Unit)? = null

    fun clearQueueAll() {
        val ctrl = activeController
        if (ctrl != null) {
            ctrl.clearQueue()
        } else {
            queueItems = emptyList()
            queueIndex = 0
            lastRequest = null
            currentTitle = ""
            playbackEnded = false
            notifyChanged()
        }
    }

    fun notifyChanged() {
        statusListener?.invoke()
    }

    fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return "IP bulunamadı"
    }
}
