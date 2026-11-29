package com.arcturus.browser.reader

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class ReaderModeExtractorTest {

    @Test
    fun `extracts clean article content and strips scripts`() {
        val raw = """
            <html>
              <head><title>Ignored Header</title><meta property="og:title" content="Arcturus v10 Release" /></head>
              <body>
                <nav>Home | Settings</nav>
                <article>
                  <h1>Arcturus v10 Release</h1>
                  <p>Arcturus v10 brings Per-Site Smart Core Routing, Tab Spaces, DevTools Pro, and Reader Mode directly into a compact mobile browser.</p>
                  <p>Offline archives store clean, script-free snapshots inside private application storage so long articles remain readable offline.</p>
                  <script>alert('xss');</script>
                </article>
              </body>
            </html>
        """.trimIndent()

        val article = ReaderModeExtractor.extract(raw, "https://example.com/post")
        assertThat(article).isNotNull
        assertThat(article!!.title).isEqualTo("Arcturus v10 Release")
        assertThat(article.bodyHtml).doesNotContain("<script")
        assertThat(article.plainText).contains("Offline archives store clean")

        val rendered = ReaderModeExtractor.renderHtml(article, darkTheme = true, blackTheme = false)
        assertThat(rendered).contains("<h1>Arcturus v10 Release</h1>")
    }
}
