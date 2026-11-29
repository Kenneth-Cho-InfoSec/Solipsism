package com.arcturus.browser.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilingualReaderEngineTest {

    @Test
    fun `extractParagraphs and buildBilingualHtml interleave translations`() {
        val article = ReaderArticle(
            title = "Test Article",
            byline = null,
            bodyHtml = "<p>First long paragraph for testing extraction.</p><p>Second long paragraph for testing.</p>",
            plainText = "",
        )
        val paras = BilingualReaderEngine.extractParagraphs(article.bodyHtml)
        assertEquals(2, paras.size)

        val html = BilingualReaderEngine.buildBilingualHtml(
            article = article,
            originalParagraphs = paras,
            translatedParagraphs = listOf("Premier paragraphe.", "Deuxieme paragraphe."),
            darkTheme = false,
            blackTheme = false,
        )
        assertTrue(html.contains("First long paragraph"))
        assertTrue(html.contains("Premier paragraphe."))
    }
}
