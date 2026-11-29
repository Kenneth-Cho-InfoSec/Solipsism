package com.arcturus.browser.browser.console

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentLinkedQueue

enum class NetworkThrottleMode {
    NONE,
    SLOW_3G,
    OFFLINE,
}

/**
 * In-memory log of network requests intercepted by the WebView client, with active
 * throttle state and HAR 1.2 export for Console+ DevTools.
 */
object NetworkLog {
    data class Entry(
        val url: String,
        val status: Int,
        val sizeBytes: Long,
        val durationMs: Long,
        val timestamp: Long,
        val method: String = "GET",
        val mimeType: String = "",
        val blocked: Boolean = false,
        val requestHeaders: Map<String, String> = emptyMap(),
    )

    @Volatile var throttleMode: NetworkThrottleMode = NetworkThrottleMode.NONE

    private val entries = ConcurrentLinkedQueue<Entry>()

    fun record(
        url: String,
        status: Int,
        sizeBytes: Long,
        durationMs: Long,
        method: String = "GET",
        mimeType: String = "",
        blocked: Boolean = false,
        requestHeaders: Map<String, String> = emptyMap(),
    ) {
        entries.add(
            Entry(
                url = url,
                status = status,
                sizeBytes = sizeBytes,
                durationMs = durationMs,
                timestamp = System.currentTimeMillis(),
                method = method,
                mimeType = mimeType,
                blocked = blocked,
                requestHeaders = requestHeaders,
            )
        )
        while (entries.size > MAX_ENTRIES) entries.poll()
    }

    fun all(): List<Entry> = entries.toList()

    fun clear() = entries.clear()

    fun exportHarJson(): String {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val harEntries = JSONArray()
        for (entry in entries) {
            val headersArr = JSONArray()
            entry.requestHeaders.forEach { (k, v) ->
                headersArr.put(JSONObject().put("name", k).put("value", v))
            }
            val requestObj = JSONObject()
                .put("method", entry.method)
                .put("url", entry.url)
                .put("httpVersion", "HTTP/1.1")
                .put("headers", headersArr)
                .put("queryString", JSONArray())
                .put("cookies", JSONArray())
                .put("headersSize", -1)
                .put("bodySize", -1)
            val contentObj = JSONObject()
                .put("size", entry.sizeBytes)
                .put("mimeType", entry.mimeType.ifBlank { "application/octet-stream" })
            val responseObj = JSONObject()
                .put("status", entry.status)
                .put("statusText", if (entry.blocked) "Blocked" else "OK")
                .put("httpVersion", "HTTP/1.1")
                .put("headers", JSONArray())
                .put("cookies", JSONArray())
                .put("content", contentObj)
                .put("redirectURL", "")
                .put("headersSize", -1)
                .put("bodySize", entry.sizeBytes)
            harEntries.put(
                JSONObject()
                    .put("startedDateTime", isoFormat.format(Date(entry.timestamp)))
                    .put("time", entry.durationMs)
                    .put("request", requestObj)
                    .put("response", responseObj)
                    .put("cache", JSONObject())
                    .put(
                        "timings",
                        JSONObject()
                            .put("send", 0)
                            .put("wait", entry.durationMs)
                            .put("receive", 0),
                    ),
            )
        }
        val log = JSONObject()
            .put("version", "1.2")
            .put("creator", JSONObject().put("name", "Arcturus Browser").put("version", "10.0.0"))
            .put("entries", harEntries)
        return JSONObject().put("log", log).toString(2)
    }

    private const val MAX_ENTRIES = 200
}
