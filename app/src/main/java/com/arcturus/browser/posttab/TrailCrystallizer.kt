package com.arcturus.browser.posttab

import android.text.TextUtils
import com.arcturus.browser.browser.tab.TabModel
import com.arcturus.browser.reader.OfflineArchiveStore
import com.arcturus.browser.reader.OfflineArticle
import com.arcturus.browser.reader.PageNotesStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Compiles a multi-tab trail branch into a single deduplicated offline Research Card via Cremona.
 */
@Singleton
class TrailCrystallizer @Inject constructor(
    private val offlineArchiveStore: OfflineArchiveStore,
    private val pageNotesStore: PageNotesStore,
) {
    fun crystallize(trailTitle: String, branchTabs: List<TabModel>): OfflineArticle? {
        if (branchTabs.isEmpty()) return null
        val entries = branchTabs.map { tab ->
            val clips = pageNotesStore.forUrl(tab.url)
                .joinToString(" | ") { it.quote.ifBlank { it.note } }
            Triple(tab.title, tab.url, clips)
        }
        val markdown = CremonaPostTabEngine.crystallizeTrail(trailTitle, entries)
        val html = renderMarkdownToHtml(trailTitle, markdown)
        val primaryUrl = branchTabs.first().url.ifBlank { "about:trail" }
        return offlineArchiveStore.save("[Trail] $trailTitle", primaryUrl, html)
    }

    private fun renderMarkdownToHtml(title: String, markdown: String): String {
        val escapedTitle = TextUtils.htmlEncode(title)
        val escapedBody = TextUtils.htmlEncode(markdown).replace("\n", "<br/>")
        return """
            <!doctype html>
            <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>$escapedTitle</title>
            <style>body{font-family:sans-serif;max-width:720px;margin:24px auto;padding:0 16px;line-height:1.55;}</style>
            </head><body><pre style="white-space:pre-wrap;font-family:inherit;">$escapedBody</pre></body></html>
        """.trimIndent()
    }
}
