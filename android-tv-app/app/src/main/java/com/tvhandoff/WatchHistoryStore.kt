package com.tvhandoff

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val request: PlayRequest,
    val positionSec: Long,
    val durationSec: Long,
    val updatedAt: Long
) {
    fun toResumeRequest(): PlayRequest {
        val resumePos = if (durationSec > 30L && positionSec >= durationSec - 15L) {
            0L
        } else {
            positionSec.coerceAtLeast(0L)
        }
        return request.copy(positionSec = resumePos)
    }
}

object WatchHistoryStore {
    private const val PREFS_NAME = "tv_handoff_prefs"
    private const val KEY_HISTORY = "watch_history_v1"
    private const val KEY_SUB_SIZE = "subtitle_size_mode"
    private const val KEY_SUB_STYLE = "subtitle_style_mode"
    private const val KEY_RESIZE_MODE = "player_resize_mode"
    private const val KEY_SEEK_STEP = "player_seek_step_sec"
    private const val MAX_ITEMS = 15

    fun getSubtitleSizeMode(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_SUB_SIZE, 1) // 0=Küçük, 1=Normal, 2=Büyük, 3=Çok Büyük
    }

    fun setSubtitleSizeMode(context: Context, mode: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SUB_SIZE, mode.coerceIn(0, 3)).apply()
    }

    fun getSubtitleStyleMode(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_SUB_STYLE, 0) // 0=Varsayılan, 1=Sarı+Gölge, 2=Beyaz+Gölge, 3=Yüksek Kontrast
    }

    fun setSubtitleStyleMode(context: Context, mode: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SUB_STYLE, mode.coerceIn(0, 3)).apply()
    }

    fun getResizeMode(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_RESIZE_MODE, 0) // 0=Fit, 1=Zoom, 2=Fill, 3=FixedWidth, 4=FixedHeight
    }

    fun setResizeMode(context: Context, mode: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_RESIZE_MODE, mode.coerceIn(0, 4)).apply()
    }

    fun getSeekStepSec(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_SEEK_STEP, 10).coerceIn(5, 60)
    }

    fun setSeekStepSec(context: Context, sec: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SEEK_STEP, sec.coerceIn(5, 60)).apply()
    }

    fun saveOrUpdate(
        context: Context,
        request: PlayRequest,
        positionSec: Long,
        durationSec: Long
    ) {
        if (request.url.isBlank() || request.isYouTube) return
        try {
            val current = getAll(context).toMutableList()
            current.removeAll { it.request.url == request.url }
            current.add(
                0,
                HistoryEntry(
                    request = request.copy(positionSec = positionSec.coerceAtLeast(0L)),
                    positionSec = positionSec.coerceAtLeast(0L),
                    durationSec = durationSec.coerceAtLeast(0L),
                    updatedAt = System.currentTimeMillis()
                )
            )
            val trimmed = current.take(MAX_ITEMS)
            val arr = JSONArray()
            for (entry in trimmed) {
                arr.put(serializeEntry(entry))
            }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    fun getAll(context: Context): List<HistoryEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<HistoryEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                deserializeEntry(obj)?.let { list.add(it) }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clear(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private fun serializeEntry(entry: HistoryEntry): JSONObject {
        val req = entry.request
        val headersObj = JSONObject()
        for ((k, v) in req.headers) {
            headersObj.put(k, v)
        }
        val subsArr = JSONArray()
        for (sub in req.subtitles) {
            subsArr.put(
                JSONObject().apply {
                    put("url", sub.url)
                    put("label", sub.label)
                    put("lang", sub.lang)
                }
            )
        }
        return JSONObject().apply {
            put("url", req.url)
            put("pageUrl", req.pageUrl)
            put("title", req.title)
            put("kind", req.kind)
            put("headers", headersObj)
            put("subtitles", subsArr)
            put("positionSec", entry.positionSec)
            put("durationSec", entry.durationSec)
            put("updatedAt", entry.updatedAt)
        }
    }

    private fun deserializeEntry(obj: JSONObject): HistoryEntry? {
        val url = obj.optString("url", "").trim()
        if (url.isBlank()) return null

        val headersMap = hashMapOf<String, String>()
        val headersObj = obj.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = headersObj.optString(k, "")
                if (v.isNotBlank()) headersMap[k] = v
            }
        }

        val subsList = arrayListOf<SubtitleTrack>()
        val subsArr = obj.optJSONArray("subtitles")
        if (subsArr != null) {
            for (i in 0 until subsArr.length()) {
                val s = subsArr.optJSONObject(i) ?: continue
                val subUrl = s.optString("url", "").trim()
                if (subUrl.isNotBlank()) {
                    subsList.add(
                        SubtitleTrack(
                            url = subUrl,
                            label = s.optString("label", "Altyazı"),
                            lang = s.optString("lang", "tr")
                        )
                    )
                }
            }
        }

        val pos = obj.optLong("positionSec", 0L).coerceAtLeast(0L)
        val dur = obj.optLong("durationSec", 0L).coerceAtLeast(0L)
        val req = PlayRequest(
            url = url,
            pageUrl = obj.optString("pageUrl", ""),
            title = obj.optString("title", "Video").ifBlank { "Video" },
            kind = obj.optString("kind", ""),
            positionSec = pos,
            headers = headersMap,
            subtitles = subsList,
            isYouTube = false
        )
        return HistoryEntry(
            request = req,
            positionSec = pos,
            durationSec = dur,
            updatedAt = obj.optLong("updatedAt", 0L)
        )
    }
}
