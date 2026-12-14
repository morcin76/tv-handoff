package com.tvhandoff.mobile

data class CapturedStream(
    val url: String,
    val kind: String,
    val isMaster: Boolean,
    val priority: Int,
    val headers: Map<String, String>,
    val capturedAt: Long = System.currentTimeMillis(),
    val isYouTube: Boolean = false,
    val metaLabel: String = ""
)

data class CapturedSubtitle(
    val url: String,
    val label: String,
    val headers: Map<String, String> = emptyMap()
)

data class QueueEntry(
    val url: String,
    val pageUrl: String,
    val title: String,
    val kind: String,
    val headers: Map<String, String>,
    val subtitles: List<CapturedSubtitle> = emptyList()
)

data class BookmarkItem(
    val title: String,
    val url: String
)

data class TvStatus(
    val ok: Boolean = false,
    val deviceName: String = "Android TV",
    val version: String = "?",
    val playing: Boolean = false,
    val paused: Boolean = false,
    val title: String = "",
    val positionSec: Int = 0,
    val durationSec: Int = 0,
    val queueSize: Int = 0,
    val queueIndex: Int = 0
)
