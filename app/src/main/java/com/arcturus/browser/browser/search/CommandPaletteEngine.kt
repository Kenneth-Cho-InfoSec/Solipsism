package com.arcturus.browser.browser.search

enum class PaletteCategory(val tag: String) {
    ACTION("ACTION"),
    TAB("TAB"),
    SPACE("SPACE"),
    BOOKMARK("BOOKMARK"),
    HISTORY("HISTORY"),
    OFFLINE("OFFLINE"),
    SETTINGS("SETTINGS"),
}

data class PaletteItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: PaletteCategory,
    val payload: String = "",
)

/**
 * Pure fuzzy-search and ranking engine for the Universal Command Palette (`>` / Ctrl+K).
 */
object CommandPaletteEngine {

    fun filterAndRank(
        rawQuery: String,
        items: List<PaletteItem>,
        limit: Int = 40,
    ): List<PaletteItem> {
        val cleaned = rawQuery.trimStart().removePrefix(">").trim()
        val (categoryFilter, query) = parseCategoryPrefix(cleaned)
        val scoped = if (categoryFilter == null) {
            items
        } else {
            items.filter { it.category == categoryFilter }
        }
        if (query.isEmpty()) return scoped.take(limit)

        return scoped
            .mapNotNull { item ->
                val score = scoreMatch(query, item.title, item.subtitle)
                if (score == Int.MIN_VALUE) null else item to score
            }
            .sortedWith(
                compareByDescending<Pair<PaletteItem, Int>> { it.second }
                    .thenBy { it.first.category.ordinal }
                    .thenBy { it.first.title },
            )
            .take(limit)
            .map { it.first }
    }

    fun scoreMatch(query: String, title: String, subtitle: String): Int {
        val q = query.lowercase()
        val t = title.lowercase()
        val s = subtitle.lowercase()
        if (q.isEmpty()) return 0

        if (t == q) return 10_000
        if (t.startsWith(q)) return 8_000 - (t.length - q.length)
        if (t.contains(" $q")) return 6_000 - t.indexOf(" $q")
        if (t.contains(q)) return 4_000 - t.indexOf(q)
        if (s.contains(q)) return 2_000 - s.indexOf(q)

        val titleFuzzy = fuzzySubsequenceScore(q, t)
        if (titleFuzzy != Int.MIN_VALUE) return 1_000 + titleFuzzy

        val subFuzzy = fuzzySubsequenceScore(q, s)
        if (subFuzzy != Int.MIN_VALUE) return 300 + subFuzzy

        return Int.MIN_VALUE
    }

    private fun parseCategoryPrefix(query: String): Pair<PaletteCategory?, String> {
        val lower = query.lowercase()
        val mapping = listOf(
            "@tabs" to PaletteCategory.TAB,
            "@tab" to PaletteCategory.TAB,
            "@spaces" to PaletteCategory.SPACE,
            "@space" to PaletteCategory.SPACE,
            "@bookmarks" to PaletteCategory.BOOKMARK,
            "@bookmark" to PaletteCategory.BOOKMARK,
            "@history" to PaletteCategory.HISTORY,
            "@offline" to PaletteCategory.OFFLINE,
            "@settings" to PaletteCategory.SETTINGS,
            "@actions" to PaletteCategory.ACTION,
        )
        for ((prefix, cat) in mapping) {
            if (lower == prefix) return cat to ""
            if (lower.startsWith("$prefix ")) {
                return cat to query.drop(prefix.length).trim()
            }
        }
        return null to query
    }

    private fun fuzzySubsequenceScore(query: String, target: String): Int {
        var qi = 0
        var lastMatch = -1
        var gapPenalty = 0
        for (ti in target.indices) {
            if (qi < query.length && target[ti] == query[qi]) {
                if (lastMatch >= 0) gapPenalty += (ti - lastMatch - 1)
                lastMatch = ti
                qi++
            }
        }
        return if (qi == query.length) (500 - gapPenalty).coerceAtLeast(1) else Int.MIN_VALUE
    }
}
