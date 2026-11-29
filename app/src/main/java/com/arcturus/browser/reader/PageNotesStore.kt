package com.arcturus.browser.reader

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class PageClip(
    val id: String,
    val url: String,
    val pageTitle: String,
    val quote: String,
    val note: String,
    val colorHex: String,
    val createdAtMs: Long,
)

/**
 * Stores per-page text highlights and research notes ("Web Clipper"),
 * with Markdown export and non-destructive live DOM highlighting JS.
 */
@Singleton
class PageNotesStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()

    fun all(): List<PageClip> = synchronized(lock) { readAll() }

    fun forUrl(url: String): List<PageClip> {
        val clean = url.substringBefore('#')
        return all().filter { it.url.substringBefore('#') == clean }
    }

    fun add(
        url: String,
        pageTitle: String,
        quote: String,
        note: String,
        colorHex: String = DEFAULT_COLOR_HEX,
    ): PageClip = synchronized(lock) {
        val clip = PageClip(
            id = UUID.randomUUID().toString(),
            url = url,
            pageTitle = pageTitle.ifBlank { url },
            quote = quote.trim(),
            note = note.trim(),
            colorHex = colorHex,
            createdAtMs = System.currentTimeMillis(),
        )
        val updated = listOf(clip) + readAll()
        persist(updated.take(MAX_CLIPS))
        clip
    }

    fun delete(id: String) = synchronized(lock) {
        persist(readAll().filterNot { it.id == id })
    }

    fun clearAll() = synchronized(lock) {
        persist(emptyList())
    }

    fun exportMarkdown(clips: List<PageClip> = all()): String = buildString {
        clips.forEachIndexed { index, clip ->
            if (index > 0) append("\n---\n\n")
            append("## ").append(clip.pageTitle).append('\n')
            if (clip.quote.isNotBlank()) {
                append("> ").append(clip.quote.replace("\n", "\n> ")).append('\n')
            }
            if (clip.note.isNotBlank()) {
                append(clip.note).append('\n')
            }
            append("[Source](").append(clip.url).append(")\n")
        }
    }

    private fun readAll(): List<PageClip> {
        val raw = preferences.getString(KEY_PAGE_CLIPS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf(String::isNotBlank) ?: continue
                val url = obj.optString("url").takeIf(String::isNotBlank) ?: continue
                add(
                    PageClip(
                        id = id,
                        url = url,
                        pageTitle = obj.optString("pageTitle", url),
                        quote = obj.optString("quote"),
                        note = obj.optString("note"),
                        colorHex = obj.optString("colorHex", DEFAULT_COLOR_HEX),
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                    ),
                )
            }
        }
    }

    private fun persist(clips: List<PageClip>) {
        val arr = JSONArray()
        clips.forEach { clip ->
            arr.put(
                JSONObject()
                    .put("id", clip.id)
                    .put("url", clip.url)
                    .put("pageTitle", clip.pageTitle)
                    .put("quote", clip.quote)
                    .put("note", clip.note)
                    .put("colorHex", clip.colorHex)
                    .put("createdAtMs", clip.createdAtMs),
            )
        }
        preferences.edit { putString(KEY_PAGE_CLIPS, arr.toString()) }
    }

    companion object {
        const val DEFAULT_COLOR_HEX = "#FFE082"
        private const val KEY_PAGE_CLIPS = "pageResearchClips"
        private const val MAX_CLIPS = 200

        fun buildHighlightJs(clips: List<PageClip>): String {
            val payload = JSONArray()
            clips.filter { it.quote.length >= 3 }.forEach { clip ->
                payload.put(
                    JSONObject()
                        .put("quote", clip.quote)
                        .put("color", clip.colorHex),
                )
            }
            return """
                (() => {
                  const items = $payload;
                  if (!items.length || !document.body) return;
                  const walk = (node, quote, color) => {
                    if (node.nodeType === 3) {
                      const idx = node.nodeValue.indexOf(quote);
                      if (idx >= 0 && node.parentNode && node.parentNode.nodeName !== 'MARK') {
                        const range = document.createRange();
                        range.setStart(node, idx);
                        range.setEnd(node, idx + quote.length);
                        const mark = document.createElement('mark');
                        mark.style.backgroundColor = color;
                        mark.style.color = '#111';
                        mark.style.padding = '1px 2px';
                        mark.style.borderRadius = '3px';
                        try { range.surroundContents(mark); } catch (_) {}
                        return true;
                      }
                    } else if (node.nodeType === 1 && node.nodeName !== 'SCRIPT' && node.nodeName !== 'STYLE') {
                      for (let i = 0; i < node.childNodes.length; i++) {
                        if (walk(node.childNodes[i], quote, color)) return true;
                      }
                    }
                    return false;
                  };
                  items.forEach((it) => walk(document.body, it.quote, it.color));
                })();
            """.trimIndent()
        }
    }
}
