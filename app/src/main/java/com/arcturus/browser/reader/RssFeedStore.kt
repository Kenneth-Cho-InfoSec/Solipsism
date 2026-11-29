package com.arcturus.browser.reader

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class RssSubscription(
    val id: String,
    val title: String,
    val feedUrl: String,
)

/**
 * Local RSS/Atom feed subscription store and OkHttp fetcher.
 */
@Singleton
class RssFeedStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()

    fun subscriptions(): List<RssSubscription> = synchronized(lock) {
        val raw = preferences.getString(KEY_SUBS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf(String::isNotBlank) ?: continue
                val url = obj.optString("feedUrl").takeIf(String::isNotBlank) ?: continue
                add(RssSubscription(id, obj.optString("title", url), url))
            }
        }
    }

    fun subscribe(feedUrl: String, title: String = ""): RssSubscription = synchronized(lock) {
        val existing = subscriptions().firstOrNull { it.feedUrl == feedUrl }
        if (existing != null) return existing
        val created = RssSubscription(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { feedUrl },
            feedUrl = feedUrl,
        )
        persistSubs(subscriptions() + created)
        created
    }

    fun unsubscribe(id: String) = synchronized(lock) {
        persistSubs(subscriptions().filterNot { it.id == id })
    }

    fun cachedEntries(): List<RssEntry> = synchronized(lock) {
        val raw = preferences.getString(KEY_ENTRIES, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").takeIf(String::isNotBlank) ?: continue
                val link = obj.optString("link").takeIf(String::isNotBlank) ?: continue
                add(
                    RssEntry(
                        title = title,
                        link = link,
                        feedTitle = obj.optString("feedTitle"),
                        published = obj.optString("published"),
                    ),
                )
            }
        }
    }

    fun refreshAll(client: OkHttpClient): Int {
        val subs = subscriptions()
        if (subs.isEmpty()) return 0
        val collected = mutableListOf<RssEntry>()
        subs.forEach { sub ->
            runCatching {
                val req = Request.Builder().url(sub.feedUrl).get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val xml = resp.body.string()
                        val (resolvedTitle, entries) = RssFeedParser.parseFeed(xml, sub.feedUrl)
                        if (sub.title == sub.feedUrl && resolvedTitle.isNotBlank()) {
                            synchronized(lock) {
                                persistSubs(subscriptions().map {
                                    if (it.id == sub.id) it.copy(title = resolvedTitle) else it
                                })
                            }
                        }
                        collected += entries.take(15)
                    }
                }
            }
        }
        synchronized(lock) {
            val arr = JSONArray()
            collected.take(MAX_CACHED_ENTRIES).forEach { e ->
                arr.put(
                    JSONObject()
                        .put("title", e.title)
                        .put("link", e.link)
                        .put("feedTitle", e.feedTitle)
                        .put("published", e.published),
                )
            }
            preferences.edit { putString(KEY_ENTRIES, arr.toString()) }
        }
        return collected.size
    }

    private fun persistSubs(list: List<RssSubscription>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("title", s.title)
                    .put("feedUrl", s.feedUrl),
            )
        }
        preferences.edit { putString(KEY_SUBS, arr.toString()) }
    }

    private companion object {
        const val KEY_SUBS = "rssSubscriptions"
        const val KEY_ENTRIES = "rssCachedEntries"
        const val MAX_CACHED_ENTRIES = 60
    }
}
