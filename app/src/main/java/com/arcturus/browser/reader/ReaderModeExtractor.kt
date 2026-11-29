package com.arcturus.browser.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist

data class ReaderArticle(
    val title: String,
    val byline: String?,
    val bodyHtml: String,
    val plainText: String,
)

/**
 * Extracts and sanitizes readable article HTML and text from web pages using Jsoup.
 */
object ReaderModeExtractor {

    private val READER_SAFELIST: Safelist = Safelist.relaxed()
        .addTags("article", "section", "figure", "figcaption", "pre", "code", "blockquote")
        .addAttributes(":all", "class")
        .preserveRelativeLinks(false)

    fun extract(rawHtml: String, baseUrl: String): ReaderArticle? {
        if (rawHtml.isBlank()) return null
        val doc: Document = Jsoup.parse(rawHtml, baseUrl)
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.title().trim().ifBlank { baseUrl }
        val byline = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("[rel=author], .byline, .author")?.text()?.trim()?.takeIf { it.isNotEmpty() }

        doc.select("script, style, noscript, iframe, nav, footer, header, aside, form, button, svg").remove()

        val root = selectMainContainer(doc) ?: return null
        val cleanedBody = Jsoup.clean(root.html(), baseUrl, READER_SAFELIST)
        val plain = buildString {
            append(title)
            val bodyText = Jsoup.parseBodyFragment(cleanedBody).text().trim()
            if (bodyText.isNotEmpty()) {
                append("\n\n")
                append(bodyText)
            }
        }.trim()
        if (plain.length < MIN_ARTICLE_CHARS) return null
        return ReaderArticle(
            title = title,
            byline = byline,
            bodyHtml = cleanedBody,
            plainText = plain,
        )
    }

    fun extractPlainText(rawHtml: String, baseUrl: String): String =
        extract(rawHtml, baseUrl)?.plainText ?: Jsoup.parse(rawHtml, baseUrl).body().text().trim()

    fun renderHtml(
        article: ReaderArticle,
        darkTheme: Boolean,
        blackTheme: Boolean,
        fontSizePx: Int = 18,
    ): String {
        val bg = when {
            blackTheme -> "#000000"
            darkTheme -> "#121316"
            else -> "#FAF8F4"
        }
        val fg = if (darkTheme || blackTheme) "#ECECEC" else "#1E1F23"
        val muted = if (darkTheme || blackTheme) "#9FA4AF" else "#5D6270"
        val accent = if (darkTheme || blackTheme) "#7CB2FF" else "#1A5DC8"
        val escapedTitle = org.jsoup.nodes.Entities.escape(article.title)
        val bylineHtml = article.byline?.let {
            "<p class=\"byline\">${org.jsoup.nodes.Entities.escape(it)}</p>"
        }.orEmpty()
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            <title>$escapedTitle</title>
            <style>
              body { background: $bg; color: $fg; font-family: Georgia, serif; font-size: ${fontSizePx}px; line-height: 1.65; margin: 0 auto; padding: 24px 20px 64px; max-width: 700px; word-wrap: break-word; }
              h1 { font-family: sans-serif; font-size: 1.6em; line-height: 1.25; margin-bottom: 8px; }
              .byline { color: $muted; font-family: sans-serif; font-size: 0.85em; margin-top: 0; margin-bottom: 24px; }
              a { color: $accent; }
              img, video { max-width: 100%; height: auto; border-radius: 10px; }
              pre, code { font-family: monospace; background: rgba(127,127,127,0.14); padding: 2px 5px; border-radius: 6px; overflow-x: auto; }
              blockquote { border-left: 3px solid $accent; margin-left: 0; padding-left: 14px; color: $muted; }
            </style>
            </head>
            <body>
              <h1>$escapedTitle</h1>
              $bylineHtml
              ${article.bodyHtml}
            </body>
            </html>
        """.trimIndent()
    }

    private fun selectMainContainer(doc: Document): Element? {
        doc.selectFirst("article, main, [role=main]")?.let { candidate ->
            if (candidate.text().length >= MIN_ARTICLE_CHARS) return candidate
        }
        val bestBlock = doc.select("div, section")
            .maxByOrNull { el ->
                val pChars = el.select("p").sumOf { it.text().length }
                pChars
            }
        return bestBlock?.takeIf { it.text().length >= MIN_ARTICLE_CHARS } ?: doc.body()
    }

    private const val MIN_ARTICLE_CHARS = 80
}
