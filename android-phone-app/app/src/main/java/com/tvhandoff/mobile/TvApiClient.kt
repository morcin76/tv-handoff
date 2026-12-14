package com.tvhandoff.mobile

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class TvApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun getStatus(baseUrl: String): TvStatus? {
        return try {
            val req = Request.Builder().url("$baseUrl/status").get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = res.body?.string() ?: return null
                val json = JSONObject(body)
                TvStatus(
                    ok = json.optBoolean("ok", true),
                    deviceName = json.optString("deviceName", "Android TV"),
                    version = json.optString("version", "?"),
                    playing = json.optBoolean("playing", false),
                    paused = json.optBoolean("paused", false),
                    title = json.optString("title", ""),
                    positionSec = json.optInt("positionSec", 0),
                    durationSec = json.optInt("durationSec", 0),
                    queueSize = json.optInt("queueSize", 0),
                    queueIndex = json.optInt("queueIndex", 0)
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun play(
        baseUrl: String,
        stream: CapturedStream,
        title: String,
        pageUrl: String,
        positionSec: Int,
        subtitles: List<CapturedSubtitle>
    ): Result<Unit> {
        val payload = JSONObject().apply {
            put("url", stream.url)
            put("pageUrl", pageUrl)
            put("title", title)
            put("kind", stream.kind)
            put("positionSec", positionSec)
            put("isYouTube", stream.isYouTube)
            put("headers", JSONObject().apply {
                stream.headers.forEach { (k, v) -> put(k, v) }
            })
            put("subtitles", JSONArray().apply {
                subtitles.forEach { sub ->
                    put(JSONObject().apply {
                        put("url", sub.url)
                        put("label", sub.label)
                        put("lang", "tr")
                    })
                }
            })
        }
        return postJson("$baseUrl/play", payload)
    }

    fun sendQueue(baseUrl: String, items: List<QueueEntry>, append: Boolean): Result<Unit> {
        val arr = JSONArray()
        items.forEach { entry ->
            arr.put(JSONObject().apply {
                put("url", entry.url)
                put("pageUrl", entry.pageUrl)
                put("title", entry.title)
                put("kind", entry.kind)
                put("positionSec", 0)
                put("isYouTube", false)
                put("headers", JSONObject().apply {
                    entry.headers.forEach { (k, v) -> put(k, v) }
                })
                put("subtitles", JSONArray().apply {
                    entry.subtitles.forEach { sub ->
                        put(JSONObject().apply {
                            put("url", sub.url)
                            put("label", sub.label)
                            put("lang", "tr")
                        })
                    }
                })
            })
        }
        val payload = JSONObject().apply {
            put("items", arr)
            put("startIndex", 0)
            put("append", append)
        }
        return postJson("$baseUrl/queue", payload)
    }

    fun sendControl(baseUrl: String, action: String, positionSec: Int? = null): Result<Unit> {
        val payload = JSONObject().apply {
            put("action", action)
            if (positionSec != null) put("positionSec", positionSec)
        }
        return postJson("$baseUrl/control", payload)
    }

    fun openUrlInTvBrowser(baseUrl: String, url: String): Result<Unit> {
        val payload = JSONObject().apply { put("url", url) }
        return postJson("$baseUrl/open-url", payload)
    }

    private fun postJson(url: String, json: JSONObject): Result<Unit> {
        return try {
            val body = json.toString().toRequestBody(jsonMediaType)
            val req = Request.Builder().url(url).post(body).build()
            client.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return Result.failure(RuntimeException("HTTP ${res.code}"))
                }
                if (text.isNotBlank()) {
                    val parsed = runCatching { JSONObject(text) }.getOrNull()
                    if (parsed != null && !parsed.optBoolean("ok", true)) {
                        return Result.failure(RuntimeException(parsed.optString("error", "TV hatası")))
                    }
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
