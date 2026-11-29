package com.arcturus.browser.reader

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities

/**
 * Paragraph extraction, LibreTranslate-compatible translation, and interleaved
 * bilingual HTML rendering for Reader Mode.
 */
object BilingualReaderEngine {

    fun extractParagraphs(bodyHtml: String, maxParagraphs: Int = 25): List<String> {
        if (bodyHtml.isBlank()) return emptyList()
        val doc = Jsoup.parseBodyFragment(bodyHtml)
        return doc.select("p, li, blockquote")
            .map { it.text().trim() }
            .filter { it.length >= 12 }
            .take(maxParagraphs)
    }

    fun buildBilingualHtml(
        article: ReaderArticle,
        originalParagraphs: List<String>,
        translatedParagraphs: List<String>,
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
        val cardBg = if (darkTheme || blackTheme) "rgba(255,255,255,0.06)" else "rgba(0,0,0,0.04)"
        val escapedTitle = Entities.escape(article.title)
        val blocks = buildString {
            originalParagraphs.forEachIndexed { idx, orig ->
                append("<p>").append(Entities.escape(orig)).append("</p>\n")
                val tr = translatedParagraphs.getOrNull(idx).orEmpty()
                if (tr.isNotBlank()) {
                    append("<p class=\"tr\">").append(Entities.escape(tr)).append("</p>\n")
                }
            }
        }
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            <title>$escapedTitle</title>
            <style>
              body { background: $bg; color: $fg; font-family: Georgia, serif; font-size: ${fontSizePx}px; line-height: 1.6; margin: 0 auto; padding: 24px 20px 64px; max-width: 700px; }
              h1 { font-family: sans-serif; font-size: 1.5em; }
              .tr { background: $cardBg; border-left: 3px solid $accent; color: $muted; padding: 8px 12px; border-radius: 6px; margin-top: -6px; margin-bottom: 18px; }
            </style>
            </head>
            <body>
              <h1>$escapedTitle</h1>
              $blocks
            </body>
            </html>
        """.trimIndent()
    }

    fun translateParagraphs(
        paragraphs: List<String>,
        targetLang: String,
        endpointUrl: String,
        client: OkHttpClient,
    ): List<String> = paragraphs.map { text ->
        runCatching {
            val payload = JSONObject()
                .put("q", text)
                .put("source", "auto")
                .put("target", targetLang.ifBlank { "en" })
                .put("format", "text")
                .toString()
            val req = Request.Builder()
                .url(endpointUrl)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) "" else JSONObject(resp.body.string()).optString("translatedText")
            }
        }.getOrDefault("")
    }
}
