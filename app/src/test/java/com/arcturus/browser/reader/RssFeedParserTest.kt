package com.arcturus.browser.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class RssFeedParserTest {

    @Test
    fun `discoverFeedUrls finds rss and atom links`() {
        val html = """
            <html><head>
              <link rel="alternate" type="application/rss+xml" href="/feed.xml" />
              <link rel="alternate" type="application/atom+xml" href="https://example.com/atom.xml" />
            </head></html>
        """.trimIndent()
        val urls = RssFeedParser.discoverFeedUrls(html, "https://example.com/blog")
        assertEquals(listOf("https://example.com/feed.xml", "https://example.com/atom.xml"), urls)
    }

    @Test
    fun `parseFeed parses RSS and Atom`() {
        val rss = """
            <rss><channel><title>Tech</title>
              <item><title>Post 1</title><link>https://example.com/1</link><pubDate>Mon</pubDate></item>
            </channel></rss>
        """.trimIndent()
        val (title, items) = RssFeedParser.parseFeed(rss, "https://example.com/feed")
        assertEquals("Tech", title)
        assertEquals(1, items.size)
        assertEquals("Post 1", items.first().title)

        val atom = """
            <feed><title>Atom</title>
              <entry><title>Atom 1</title><link href="https://example.com/a1" /><updated>2026-11-27</updated></entry>
            </feed>
        """.trimIndent()
        val (aTitle, aItems) = RssFeedParser.parseFeed(atom, "https://example.com/atom")
        assertEquals("Atom", aTitle)
        assertEquals("https://example.com/a1", aItems.first().link)
    }
}
