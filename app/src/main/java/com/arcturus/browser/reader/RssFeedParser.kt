package com.arcturus.browser.reader

import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class RssEntry(
    val title: String,
    val link: String,
    val feedTitle: String,
    val published: String,
)

/**
 * Pure Jsoup XML/HTML parser for RSS 2.0, Atom feeds, and `<link rel="alternate">` discovery.
 */
object RssFeedParser {

    fun discoverFeedUrls(html: String, baseUrl: String): List<String> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, baseUrl)
        return doc.select("link[rel~=alternate]")
            .filter { el ->
                val type = el.attr("type").lowercase()
                type.contains("rss") || type.contains("atom") || type.contains("xml")
            }
            .mapNotNull { el -> el.absUrl("href").takeIf(String::isNotBlank) }
            .distinct()
    }

    fun parseFeed(xml: String, baseUrl: String): Pair<String, List<RssEntry>> {
        if (xml.isBlank()) return baseUrl to emptyList()
        val doc = Jsoup.parse(xml, baseUrl, Parser.xmlParser())
        val items = doc.select("channel > item")
        if (items.isNotEmpty()) {
            val feedTitle = doc.selectFirst("channel > title")?.text()?.trim().orEmpty().ifBlank { baseUrl }
            val entries = items.mapNotNull { item ->
                val title = item.selectFirst("title")?.text()?.trim().orEmpty()
                val link = item.selectFirst("link")?.text()?.trim().orEmpty()
                if (title.isBlank() || link.isBlank()) return@mapNotNull null
                val pub = item.selectFirst("pubDate")?.text()?.trim().orEmpty()
                RssEntry(title = title, link = link, feedTitle = feedTitle, published = pub)
            }
            return feedTitle to entries
        }

        val atomEntries = doc.select("feed > entry")
        val feedTitle = doc.selectFirst("feed > title")?.text()?.trim().orEmpty().ifBlank { baseUrl }
        val entries = atomEntries.mapNotNull { entry ->
            val title = entry.selectFirst("title")?.text()?.trim().orEmpty()
            val link = entry.selectFirst("link[href]")?.attr("href")?.trim().orEmpty()
            if (title.isBlank() || link.isBlank()) return@mapNotNull null
            val pub = entry.selectFirst("updated, published")?.text()?.trim().orEmpty()
            RssEntry(title = title, link = link, feedTitle = feedTitle, published = pub)
        }
        return feedTitle to entries
    }
}
