package com.tvhandoff.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class PrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("tv_handoff_mobile_prefs", Context.MODE_PRIVATE)

    var tvIp: String
        get() = prefs.getString("tv_ip", "192.168.1.195") ?: "192.168.1.195"
        set(value) = prefs.edit().putString("tv_ip", value.trim()).apply()

    var tvPort: Int
        get() = prefs.getInt("tv_port", 8765)
        set(value) = prefs.edit().putInt("tv_port", value).apply()

    var resumePosition: Boolean
        get() = prefs.getBoolean("resume_pos", true)
        set(value) = prefs.edit().putBoolean("resume_pos", value).apply()

    var pauseOnPhone: Boolean
        get() = prefs.getBoolean("pause_phone", true)
        set(value) = prefs.edit().putBoolean("pause_phone", value).apply()

    var desktopMode: Boolean
        get() = prefs.getBoolean("desktop_mode", false)
        set(value) = prefs.edit().putBoolean("desktop_mode", value).apply()

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("ad_block", true)
        set(value) = prefs.edit().putBoolean("ad_block", value).apply()

    var lastUrl: String
        get() = prefs.getString("last_url", "https://www.google.com") ?: "https://www.google.com"
        set(value) = prefs.edit().putString("last_url", value).apply()

    fun getTvBaseUrl(): String? {
        val ip = tvIp.trim()
        if (ip.isEmpty()) return null
        if (ip.startsWith("http://") || ip.startsWith("https://")) {
            return ip.trimEnd('/')
        }
        return "http://$ip:$tvPort"
    }

    fun getBookmarks(): MutableList<BookmarkItem> {
        val raw = prefs.getString("bookmarks_v1", null)
        if (raw.isNullOrBlank()) {
            return defaultBookmarks().toMutableList()
        }
        val list = mutableListOf<BookmarkItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(BookmarkItem(obj.optString("title"), obj.optString("url")))
            }
        } catch (_: Exception) {
            return defaultBookmarks().toMutableList()
        }
        return if (list.isEmpty()) defaultBookmarks().toMutableList() else list
    }

    fun saveBookmarks(items: List<BookmarkItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().apply {
                put("title", it.title)
                put("url", it.url)
            })
        }
        prefs.edit().putString("bookmarks_v1", arr.toString()).apply()
    }

    private fun defaultBookmarks(): List<BookmarkItem> = listOf(
        BookmarkItem("YouTube", "https://m.youtube.com"),
        BookmarkItem("Dizibox", "https://www.dizibox.live"),
        BookmarkItem("Dizipal", "https://dizipal1603.com"),
        BookmarkItem("Google", "https://www.google.com")
    )
}
