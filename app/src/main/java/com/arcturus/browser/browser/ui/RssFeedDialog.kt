package com.arcturus.browser.browser.ui

import android.content.Context
import android.widget.EditText
import android.widget.Toast
import com.arcturus.browser.R
import com.arcturus.browser.extensions.resizeAndShow
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.reader.RssFeedParser
import com.arcturus.browser.reader.RssFeedStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Local RSS/Atom feed reader and auto-discovery dialog.
 */
object RssFeedDialog {

    fun show(
        context: Context,
        scope: CoroutineScope,
        rssFeedStore: RssFeedStore,
        httpClient: OkHttpClient,
        extractPageHtml: ((String, String) -> Unit) -> Unit,
        onOpenUrl: (String) -> Unit,
    ) {
        val entries = rssFeedStore.cachedEntries()
        val labels = if (entries.isEmpty()) {
            arrayOf(context.getString(R.string.rss_feeds_empty))
        } else {
            entries.map { "${it.title}\n${it.feedTitle}" }.toTypedArray()
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rss_feeds_title)
            .setItems(labels) { _, which ->
                entries.getOrNull(which)?.let { onOpenUrl(it.link) }
            }
            .setPositiveButton(R.string.rss_feeds_refresh) { _, _ ->
                scope.launch {
                    val count = withContext(Dispatchers.IO) { rssFeedStore.refreshAll(httpClient) }
                    Toast.makeText(
                        context,
                        context.getString(R.string.rss_feeds_refreshed, count),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            .setNeutralButton(R.string.rss_feeds_subscribe) { _, _ ->
                extractPageHtml { url, html ->
                    val discovered = RssFeedParser.discoverFeedUrls(html, url)
                    promptSubscribe(context, discovered.firstOrNull().orEmpty(), rssFeedStore)
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .resizeAndShow()
    }

    private fun promptSubscribe(
        context: Context,
        initialUrl: String,
        rssFeedStore: RssFeedStore,
    ) {
        val input = EditText(context).apply {
            hint = "https://example.com/feed.xml"
            setText(initialUrl)
            setSingleLine(true)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rss_feeds_subscribe)
            .setViewWithDialogMargins(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    rssFeedStore.subscribe(url)
                    Toast.makeText(context, R.string.rss_feeds_subscribed, Toast.LENGTH_SHORT).show()
                }
            }
            .resizeAndShow()
    }
}
