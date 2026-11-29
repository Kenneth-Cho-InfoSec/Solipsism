package com.arcturus.browser.posttab

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class Watchpin(
    val id: String,
    val title: String,
    val url: String,
    val cssSelector: String,
    val lastText: String,
    val lastHash: String,
    val lastDeltaSummary: String = "",
    val lastCheckedAt: Long = System.currentTimeMillis(),
    val hasUnreadChange: Boolean = false,
)

/**
 * Local-first store for Live Element Watchpins displayed on the native homepage.
 */
@Singleton
class WatchpinStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()

    fun list(): List<Watchpin> = synchronized(lock) { readAll() }

    fun pin(title: String, url: String, cssSelector: String, initialText: String): Watchpin = synchronized(lock) {
        val diff = CremonaPostTabEngine.evaluateWatchpinDiff("", "0", initialText)
        val item = Watchpin(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { url },
            url = url,
            cssSelector = cssSelector,
            lastText = initialText.trim().take(180),
            lastHash = diff.hash,
            lastDeltaSummary = "",
            lastCheckedAt = System.currentTimeMillis(),
            hasUnreadChange = false,
        )
        val updated = (listOf(item) + readAll().filterNot { it.url == url && it.cssSelector == cssSelector })
            .take(MAX_WATCHPINS)
        writeAll(updated)
        item
    }

    fun updateValue(id: String, freshText: String): Watchpin? = synchronized(lock) {
        val current = readAll()
        val existing = current.find { it.id == id } ?: return null
        val diff = CremonaPostTabEngine.evaluateWatchpinDiff(existing.lastText, existing.lastHash, freshText)
        val updatedItem = if (diff.changed) {
            existing.copy(
                lastText = freshText.trim().take(180),
                lastHash = diff.hash,
                lastDeltaSummary = diff.summary,
                lastCheckedAt = System.currentTimeMillis(),
                hasUnreadChange = true,
            )
        } else {
            existing.copy(lastCheckedAt = System.currentTimeMillis())
        }
        writeAll(current.map { if (it.id == id) updatedItem else it })
        updatedItem
    }

    fun remove(id: String): Boolean = synchronized(lock) {
        val current = readAll()
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return false
        writeAll(next)
        true
    }

    private fun readAll(): List<Watchpin> {
        val raw = preferences.getString(KEY_WATCHPINS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id")
                val url = obj.optString("url")
                val sel = obj.optString("cssSelector")
                if (id.isBlank() || url.isBlank() || sel.isBlank()) return@mapNotNull null
                Watchpin(
                    id = id,
                    title = obj.optString("title"),
                    url = url,
                    cssSelector = sel,
                    lastText = obj.optString("lastText"),
                    lastHash = obj.optString("lastHash"),
                    lastDeltaSummary = obj.optString("lastDeltaSummary"),
                    lastCheckedAt = obj.optLong("lastCheckedAt"),
                    hasUnreadChange = obj.optBoolean("hasUnreadChange"),
                )
            }
        }.getOrElse { emptyList() }
    }

    private fun writeAll(items: List<Watchpin>) {
        val arr = JSONArray()
        items.forEach { w ->
            arr.put(
                JSONObject()
                    .put("id", w.id)
                    .put("title", w.title)
                    .put("url", w.url)
                    .put("cssSelector", w.cssSelector)
                    .put("lastText", w.lastText)
                    .put("lastHash", w.lastHash)
                    .put("lastDeltaSummary", w.lastDeltaSummary)
                    .put("lastCheckedAt", w.lastCheckedAt)
                    .put("hasUnreadChange", w.hasUnreadChange),
            )
        }
        preferences.edit { putString(KEY_WATCHPINS, arr.toString()) }
    }

    companion object {
        private const val KEY_WATCHPINS = "postTabWatchpins"
        private const val MAX_WATCHPINS = 12
    }
}
