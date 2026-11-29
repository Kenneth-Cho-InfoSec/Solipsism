package com.arcturus.browser.search

import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import kotlin.math.pow

data class SearchBang(
    val trigger: String,
    val label: String,
    val urlTemplate: String,
)

/**
 * Local zero-hop `!bang` search router and `=math` omnibox calculator.
 */
object SearchBangsEngine {

    val BUILT_IN_BANGS: List<SearchBang> = listOf(
        SearchBang("!g", "Google", "https://www.google.com/search?q=%s"),
        SearchBang("!ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
        SearchBang("!w", "Wikipedia", "https://en.wikipedia.org/wiki/Special:Search?search=%s"),
        SearchBang("!gh", "GitHub", "https://github.com/search?q=%s"),
        SearchBang("!yt", "YouTube", "https://www.youtube.com/results?search_query=%s"),
        SearchBang("!r", "Reddit", "https://www.reddit.com/search/?q=%s"),
        SearchBang("!mdn", "MDN Web Docs", "https://developer.mozilla.org/en-US/search?q=%s"),
        SearchBang("!so", "Stack Overflow", "https://stackoverflow.com/search?q=%s"),
        SearchBang("!maps", "OpenStreetMap", "https://www.openstreetmap.org/search?query=%s"),
        SearchBang("!arch", "ArchWiki", "https://wiki.archlinux.org/index.php?search=%s"),
        SearchBang("!sp", "Startpage", "https://www.startpage.com/do/search?query=%s"),
        SearchBang("!b", "Bing", "https://www.bing.com/search?q=%s"),
        SearchBang("!dict", "Wiktionary", "https://en.wiktionary.org/wiki/Special:Search?search=%s"),
    )

    fun resolveBang(
        rawQuery: String,
        customBangs: List<SearchBang> = emptyList(),
    ): String? {
        val tokens = rawQuery.trim().split(Regex("\\s+")).filter(String::isNotBlank)
        if (tokens.isEmpty()) return null

        val allBangs = (customBangs + BUILT_IN_BANGS).associateBy { it.trigger.lowercase() }
        val firstBang = allBangs[tokens.first().lowercase()]
        val lastBang = allBangs[tokens.last().lowercase()]

        val (bang, termTokens) = when {
            firstBang != null -> firstBang to tokens.drop(1)
            lastBang != null && tokens.size > 1 -> lastBang to tokens.dropLast(1)
            else -> return null
        }

        val query = termTokens.joinToString(" ")
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        return bang.urlTemplate.replace("%s", encoded)
    }

    fun evaluateMath(rawQuery: String): String? {
        val trimmed = rawQuery.trim()
        if (!trimmed.startsWith("=")) return null
        val expr = trimmed.removePrefix("=").trim()
        if (expr.isEmpty()) return null

        val result = runCatching { MathParser(expr).parse() }.getOrNull() ?: return null
        if (!result.isFinite()) return null

        val bd = BigDecimal.valueOf(result)
            .setScale(6, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return bd.toPlainString()
    }

    private class MathParser(private val input: String) {
        private var pos = 0

        fun parse(): Double {
            val value = parseExpression()
            skipWhitespace()
            require(pos == input.length) { "Unexpected trailing input" }
            return value
        }

        private fun parseExpression(): Double {
            var left = parseTerm()
            while (true) {
                skipWhitespace()
                left = when (peek()) {
                    '+' -> { pos++; left + parseTerm() }
                    '-' -> { pos++; left - parseTerm() }
                    else -> return left
                }
            }
        }

        private fun parseTerm(): Double {
            var left = parsePower()
            while (true) {
                skipWhitespace()
                left = when (peek()) {
                    '*' -> { pos++; left * parsePower() }
                    '/' -> {
                        pos++
                        val divisor = parsePower()
                        require(divisor != 0.0) { "Division by zero" }
                        left / divisor
                    }
                    '%' -> {
                        pos++
                        val divisor = parsePower()
                        require(divisor != 0.0) { "Modulo by zero" }
                        left % divisor
                    }
                    else -> return left
                }
            }
        }

        private fun parsePower(): Double {
            val base = parseUnary()
            skipWhitespace()
            return if (peek() == '^') {
                pos++
                base.pow(parsePower())
            } else {
                base
            }
        }

        private fun parseUnary(): Double {
            skipWhitespace()
            return when (peek()) {
                '+' -> { pos++; parseUnary() }
                '-' -> { pos++; -parseUnary() }
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): Double {
            skipWhitespace()
            if (peek() == '(') {
                pos++
                val value = parseExpression()
                skipWhitespace()
                require(peek() == ')') { "Missing closing parenthesis" }
                pos++
                return value
            }
            val start = pos
            while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) {
                pos++
            }
            require(pos > start) { "Expected number" }
            return input.substring(start, pos).toDouble()
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = input.getOrNull(pos)
    }
}
