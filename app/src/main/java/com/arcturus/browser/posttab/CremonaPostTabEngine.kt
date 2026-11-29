package com.arcturus.browser.posttab

import kotlin.math.abs

enum class PeekGestureVerdict(val code: Int) {
    STAY(0),
    DISMISS_DOWN(1),
    PROMOTE_UP(2),
    SNAP_SPLIT_SIDE(3);

    companion object {
        fun fromCode(code: Int): PeekGestureVerdict =
            entries.firstOrNull { it.code == code } ?: STAY
    }
}

enum class PeekLinkDecision(val code: Int) {
    NORMAL_NAV(0),
    OPEN_PEEK(1),
    FORCE_FULL_TAB(2);

    companion object {
        fun fromCode(code: Int): PeekLinkDecision =
            entries.firstOrNull { it.code == code } ?: NORMAL_NAV
    }
}

data class TrailLayoutRow(
    val tabId: Int,
    val depth: Int,
    val rootId: Int,
    val childCount: Int,
    val hidden: Boolean,
)

data class WatchpinDiffResult(
    val changed: Boolean,
    val hash: String,
    val summary: String,
)

/**
 * Facade over the Cremona-compiled native library (`libarcturus_cremona.so`),
 * with a deterministic pure-Kotlin mirror for host JVM unit tests.
 */
object CremonaPostTabEngine {
    private val nativeLoaded: Boolean = runCatching {
        System.loadLibrary("arcturus_cremona")
        true
    }.getOrDefault(false)

    val isNativeActive: Boolean
        get() = nativeLoaded

    fun classifyPeekGesture(
        dxPx: Double,
        dyPx: Double,
        dtMs: Double,
        sheetHPx: Double,
    ): PeekGestureVerdict {
        val code = if (nativeLoaded) {
            CremonaPostTabBridge.nativeClassifyPeekGesture(dxPx, dyPx, dtMs, sheetHPx)
        } else {
            fallbackClassifyPeekGesture(dxPx, dyPx, dtMs, sheetHPx)
        }
        return PeekGestureVerdict.fromCode(code)
    }

    fun classifyLinkAction(
        sourceHost: String,
        targetHost: String,
        targetUrl: String,
        peekExternalOnly: Boolean,
    ): PeekLinkDecision {
        val code = if (nativeLoaded) {
            CremonaPostTabBridge.nativeClassifyLinkAction(
                sourceHost,
                targetHost,
                targetUrl,
                peekExternalOnly,
            )
        } else {
            fallbackClassifyLinkAction(sourceHost, targetHost, targetUrl, peekExternalOnly)
        }
        return PeekLinkDecision.fromCode(code)
    }

    fun layoutTrailGraph(nodes: List<Triple<Int, Int, Boolean>>): List<TrailLayoutRow> {
        if (nodes.isEmpty()) return emptyList()
        val serialized = nodes.joinToString("\n") { (id, parentId, collapsed) ->
            "$id|$parentId|${if (collapsed) 1 else 0}"
        }
        val raw = if (nativeLoaded) {
            CremonaPostTabBridge.nativeLayoutTrailGraph(serialized)
        } else {
            fallbackLayoutTrailGraph(nodes)
        }
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size < 5) return@mapNotNull null
                val tabId = parts[0].toIntOrNull() ?: return@mapNotNull null
                val depth = parts[1].toIntOrNull() ?: 0
                val rootId = parts[2].toIntOrNull() ?: tabId
                val childCount = parts[3].toIntOrNull() ?: 0
                val hidden = (parts[4].toIntOrNull() ?: 0) != 0
                TrailLayoutRow(tabId, depth, rootId, childCount, hidden)
            }
            .toList()
    }

    fun collectTrailBranch(nodes: List<Triple<Int, Int, Boolean>>, rootTabId: Int): List<Int> {
        if (nodes.isEmpty()) return listOf(rootTabId)
        val serialized = nodes.joinToString("\n") { (id, parentId, collapsed) ->
            "$id|$parentId|${if (collapsed) 1 else 0}"
        }
        val raw = if (nativeLoaded) {
            CremonaPostTabBridge.nativeCollectTrailBranch(serialized, rootTabId.toLong())
        } else {
            fallbackCollectBranch(nodes, rootTabId)
        }
        return raw.split(',').mapNotNull { it.trim().toIntOrNull() }
    }

    fun evaluateWatchpinDiff(
        prevText: String,
        prevHash: String,
        nextText: String,
    ): WatchpinDiffResult {
        val raw = if (nativeLoaded) {
            CremonaPostTabBridge.nativeEvaluateWatchpinDiff(prevText, prevHash, nextText)
        } else {
            fallbackEvaluateWatchpinDiff(prevText, prevHash, nextText)
        }
        val parts = raw.split('|', limit = 3)
        val changed = parts.getOrNull(0) == "CHANGED"
        val hash = parts.getOrNull(1).orEmpty()
        val summary = parts.getOrNull(2).orEmpty()
        return WatchpinDiffResult(changed, hash, summary)
    }

    fun crystallizeTrail(
        trailTitle: String,
        entries: List<Triple<String, String, String>>,
    ): String {
        val serialized = entries.joinToString("\n") { (title, url, excerpt) ->
            val cleanTitle = title.replace('\t', ' ').replace('\n', ' ')
            val cleanUrl = url.replace('\t', ' ').replace('\n', ' ')
            val cleanExcerpt = excerpt.replace('\t', ' ').replace('\n', ' ')
            "$cleanTitle\t$cleanUrl\t$cleanExcerpt"
        }
        return if (nativeLoaded) {
            CremonaPostTabBridge.nativeCrystallizeTrail(trailTitle, serialized)
        } else {
            fallbackCrystallizeTrail(trailTitle, entries)
        }
    }

    private fun fallbackClassifyPeekGesture(
        dxPx: Double,
        dyPx: Double,
        dtMs: Double,
        sheetHPx: Double,
    ): Int {
        val safeDt = if (dtMs < 16.0) 0.016 else dtMs / 1000.0
        val vx = dxPx / safeDt
        val vy = dyPx / safeDt
        val absDx = abs(dxPx)
        val absDy = abs(dyPx)
        val absVx = abs(vx)
        if (absDx > absDy * 1.35 && (absDx > 140.0 || absVx > 900.0)) return 3
        if (dyPx > sheetHPx * 0.28 || vy > 1100.0) return 1
        if (dyPx < -120.0 || vy < -1100.0) return 2
        return 0
    }

    private fun fallbackClassifyLinkAction(
        sourceHost: String,
        targetHost: String,
        targetUrl: String,
        peekExternalOnly: Boolean,
    ): Int {
        val excluded = listOf(
            "/oauth", "/authorize", "/login", "/signin", "/checkout",
        ).any { targetUrl.contains(it) } ||
            listOf("accounts.google.", "stripe.com", "paypal.com").any { targetHost.contains(it) } ||
            listOf(".apk", ".pdf", ".zip").any { targetUrl.endsWith(it) }
        if (excluded) return 2
        if (sourceHost == targetHost) return if (peekExternalOnly) 0 else 1
        return 1
    }

    private fun fallbackLayoutTrailGraph(nodes: List<Triple<Int, Int, Boolean>>): String {
        val ids = nodes.map { it.first }
        val parents = nodes.map { it.second }
        val collapsed = nodes.map { it.third }
        val visited = BooleanArray(nodes.size)
        val out = mutableListOf<String>()

        fun dfs(idx: Int, depth: Int, rootId: Int, hidden: Boolean) {
            if (idx !in ids.indices || visited[idx]) return
            visited[idx] = true
            val id = ids[idx]
            val childCount = parents.count { it == id }
            out += "$id|${depth.coerceAtMost(3)}|$rootId|$childCount|${if (hidden) 1 else 0}"
            val childHidden = hidden || collapsed[idx]
            for (k in ids.indices) {
                if (parents[k] == id && !visited[k]) {
                    dfs(k, depth + 1, rootId, childHidden)
                }
            }
        }

        for (i in ids.indices) {
            val p = parents[i]
            if (p < 0 || p !in ids) dfs(i, 0, ids[i], false)
        }
        for (i in ids.indices) {
            if (!visited[i]) dfs(i, 0, ids[i], false)
        }
        return out.joinToString("\n")
    }

    private fun fallbackCollectBranch(
        nodes: List<Triple<Int, Int, Boolean>>,
        rootTabId: Int,
    ): String {
        val ids = nodes.map { it.first }
        val parents = nodes.map { it.second }
        val rootIdx = ids.indexOf(rootTabId)
        if (rootIdx < 0) return rootTabId.toString()
        val visited = BooleanArray(nodes.size)
        val out = mutableListOf<Int>()
        fun dfs(idx: Int) {
            if (idx !in ids.indices || visited[idx]) return
            visited[idx] = true
            val id = ids[idx]
            out += id
            for (k in ids.indices) {
                if (parents[k] == id && !visited[k]) dfs(k)
            }
        }
        dfs(rootIdx)
        return out.joinToString(",")
    }

    private fun fallbackEvaluateWatchpinDiff(
        prevText: String,
        prevHash: String,
        nextText: String,
    ): String {
        val normPrev = prevText.trim().replace(Regex("\\s+"), " ")
        val normNext = nextText.trim().replace(Regex("\\s+"), " ")
        val hash = fnv1a64(normNext).toString()
        if (hash == prevHash && normPrev == normNext) {
            return "UNCHANGED|$hash|"
        }
        val a = extractFirstNumber(normPrev)
        val b = extractFirstNumber(normNext)
        val summary = if (a > 0.0001 && b >= 0.0) {
            val pct = ((b - a) / a) * 100.0
            val rounded = ((pct * 10.0).toLong()) / 10.0
            val sign = if (rounded > 0.0) "+" else ""
            "$sign$rounded% ($a -> $b)"
        } else {
            "Updated"
        }
        return "CHANGED|$hash|$summary"
    }

    private fun fallbackCrystallizeTrail(
        trailTitle: String,
        entries: List<Triple<String, String, String>>,
    ): String {
        val seenUrls = HashSet<String>()
        val seenExcerpts = HashSet<String>()
        val sections = StringBuilder()
        var count = 0
        for ((title, url, excerpt) in entries) {
            if (url.isNotBlank() && seenUrls.add(url)) {
                count++
                val heading = title.ifBlank { url }
                sections.append("\n## ").append(heading).append("\nSource: ").append(url).append('\n')
                if (excerpt.isNotBlank() && seenExcerpts.add(excerpt)) {
                    sections.append('\n').append(excerpt).append('\n')
                }
            }
        }
        val digest = fnv1a64(entries.joinToString("\n") { "${it.first}\t${it.second}\t${it.third}" })
        return "# $trailTitle\n\n- Sources: $count\n- Digest: $digest\n$sections"
    }

    private fun extractFirstNumber(text: String): Double {
        val match = Regex("[0-9][0-9,]*(\\.[0-9]+)?").find(text) ?: return -1.0
        return match.value.replace(",", "").toDoubleOrNull() ?: -1.0
    }

    private fun fnv1a64(text: String): Long {
        var hash = -3750763034362895579L
        for (b in text.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (b.toLong() and 0xffL)
            hash *= 1099511628211L
        }
        return hash
    }
}
