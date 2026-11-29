package com.arcturus.browser.adblock

import android.app.Application
import com.arcturus.browser.adblock.snapshot.AdblockSnapshotManager
import com.arcturus.browser.log.Logger
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Built-in network filter engine for uBlock Origin/EasyList-style rules.
 *
 * This intentionally implements the WebView-safe network-blocking subset. Full uBlock Origin is a
 * browser extension runtime, while this app blocks WebView requests through shouldInterceptRequest.
 *
 * Network filters load from the downloaded snapshot when present, falling back
 * to the bundled asset; the snapshot file's modification time is rechecked on
 * every lookup so refreshes apply without an app restart.
 */
@Singleton
class UBlockOriginAdBlocker @Inject constructor(
    private val application: Application,
    private val snapshotManager: AdblockSnapshotManager,
    private val logger: Logger
) : AdBlocker {

    @Volatile private var filterList: UBlockOriginFilterList? = null
    @Volatile private var loadedSnapshotModified: Long = -1L
    private val loadLock = Any()

    override fun isAd(url: String): Boolean = currentFilterList().shouldBlock(url)

    override fun isAd(url: String, pageUrl: String): Boolean =
        currentFilterList().shouldBlock(url, pageUrl) || UBlockOriginYoutubeRules.shouldBlock(pageUrl, url)

    private fun currentFilterList(): UBlockOriginFilterList {
        val snapshot = snapshotManager.snapshotUboFile()
        val snapshotModified = snapshot?.lastModified() ?: -1L
        filterList?.takeIf { snapshotModified == loadedSnapshotModified }?.let { return it }
        synchronized(loadLock) {
            filterList?.takeIf { snapshotModified == loadedSnapshotModified }?.let { return it }
            val loaded = snapshot?.takeIf(File::isFile)?.let(::loadSnapshotFilterList)
                ?: loadAssetFilterList()
            filterList = loaded
            loadedSnapshotModified = snapshotModified
            return loaded
        }
    }

    private fun loadAssetFilterList(): UBlockOriginFilterList {
        return try {
            application.assets.open(FILTER_ASSET).use { inputStream ->
                BufferedReader(InputStreamReader(inputStream)).useLines { lines ->
                    UBlockOriginFilterList.parse(lines)
                }
            }
        } catch (exception: Exception) {
            logger.log(TAG, "Unable to load built-in uBlock Origin filters", exception)
            UBlockOriginFilterList(emptyList(), emptyList())
        }
    }

    private fun loadSnapshotFilterList(file: File): UBlockOriginFilterList {
        return try {
            file.bufferedReader().useLines { lines ->
                UBlockOriginFilterList.parse(lines)
            }
        } catch (exception: Exception) {
            logger.log(TAG, "Unable to load snapshot uBlock Origin filters", exception)
            loadAssetFilterList()
        }
    }

    companion object {
        private const val TAG = "UBlockOriginAdBlocker"
        private const val FILTER_ASSET = "ublock_origin_filters.txt"
    }
}

object UBlockOriginYoutubeRules {

    fun shouldBlock(pageUrl: String, requestUrl: String): Boolean {
        if (!pageUrl.isYouTubePage()) {
            return false
        }

        val request = requestUrl.lowercase()
        val host = requestUrl.host().orEmpty()

        if (host == "doubleclick.net" || host.endsWith(".doubleclick.net")) {
            return true
        }

        if (host == "googleadservices.com" || host.endsWith(".googleadservices.com")) {
            return true
        }

        if (host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtubei.googleapis.com") {
            return request.contains("/pagead/")
                || request.contains("/ptracking")
                || request.contains("/api/stats/ads")
                || request.contains("/api/stats/qoe?adformat=")
                || request.contains("/youtubei/v1/player/ad_break")
                || request.contains("adformat=")
                || request.contains("ad_type=")
                || request.contains("adunit")
                || request.contains("afv_ad_tag")
        }

        if (host == "googlevideo.com" || host.endsWith(".googlevideo.com")) {
            return request.contains("/videoplayback")
                && (request.contains("&oad=")
                || request.contains("?oad=")
                || request.contains("ctier=a")
                || request.contains("adformat=")
                || request.contains("ad_type=")
                || request.contains("adunit")
                || request.contains("afv_ad_tag"))
        }

        return false
    }

    private fun String.isYouTubePage(): Boolean {
        val host = host().orEmpty()
        return host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }
}

class UBlockOriginFilterList(
    private val blockRules: List<UBlockOriginRule>,
    private val exceptionRules: List<UBlockOriginRule>
) {

    /** Total network rules held (block + exception), for snapshot validation. */
    val ruleCount: Int get() = blockRules.size + exceptionRules.size

    fun shouldBlock(url: String, pageUrl: String = ""): Boolean {
        val host = url.host() ?: return false
        if (exceptionRules.any { it.matches(url, host, pageUrl) }) {
            return false
        }
        return blockRules.any { it.matches(url, host, pageUrl) }
    }

    companion object {
        fun parse(lines: Sequence<String>): UBlockOriginFilterList {
            val blockRules = mutableListOf<UBlockOriginRule>()
            val exceptionRules = mutableListOf<UBlockOriginRule>()

            lines.map(String::trim)
                .filter(String::isNotEmpty)
                .filterNot { it.startsWith("!") || it.startsWith("[") }
                .filterNot { it.contains("##") || it.contains("#@#") || it.contains("#?#") }
                .forEach { line ->
                    val isException = line.startsWith("@@")
                    val rule = UBlockOriginRule.from(line.removePrefix("@@")) ?: return@forEach
                    if (isException) {
                        exceptionRules += rule
                    } else {
                        blockRules += rule
                    }
                }

            return UBlockOriginFilterList(blockRules, exceptionRules)
        }
    }
}

private fun String.host(): String? = try {
    URI(this).host?.lowercase()
} catch (exception: URISyntaxException) {
    null
}

data class UBlockOriginRuleOptions(
    val includeDomains: List<String> = emptyList(),
    val excludeDomains: List<String> = emptyList(),
    val thirdPartyOnly: Boolean = false,
    val firstPartyOnly: Boolean = false,
) {
    fun matches(requestHost: String, pageUrl: String): Boolean {
        val pageHost = pageUrl.host()
        if (includeDomains.isNotEmpty()) {
            if (pageHost == null || includeDomains.none { domainMatches(pageHost, it) }) {
                return false
            }
        }
        if (excludeDomains.isNotEmpty() && pageHost != null) {
            if (excludeDomains.any { domainMatches(pageHost, it) }) {
                return false
            }
        }
        if (thirdPartyOnly) {
            if (pageHost == null || isSameSite(requestHost, pageHost)) {
                return false
            }
        }
        if (firstPartyOnly) {
            if (pageHost == null || !isSameSite(requestHost, pageHost)) {
                return false
            }
        }
        return true
    }

    companion object {
        val EMPTY = UBlockOriginRuleOptions()

        private val UNSUPPORTED_OPTIONS = setOf(
            "csp", "removeparam", "replace", "denyallow", "redirect", "redirect-rule",
            "badfilter", "generichide", "ghide", "elemhide", "ehide", "specifichide",
            "shide", "document", "doc", "popup", "popunder", "cname", "inline-script",
            "inline-font", "all",
        )

        private val TWO_LABEL_PUBLIC_SUFFIXES = setOf(
            "co.uk", "org.uk", "ac.uk", "com.au", "net.au", "co.jp", "ne.jp",
            "com.br", "com.mx", "co.in", "com.cn", "co.kr", "com.tw",
        )

        fun parse(optionsRaw: String?): UBlockOriginRuleOptions? {
            if (optionsRaw.isNullOrBlank()) return EMPTY
            val includeDomains = mutableListOf<String>()
            val excludeDomains = mutableListOf<String>()
            var thirdPartyOnly = false
            var firstPartyOnly = false

            for (rawOpt in optionsRaw.split(',')) {
                val opt = rawOpt.trim().lowercase()
                if (opt.isEmpty()) continue
                val key = opt.substringBefore('=')
                if (key in UNSUPPORTED_OPTIONS) {
                    return null
                }
                when {
                    opt == "3p" || opt == "third-party" -> thirdPartyOnly = true
                    opt == "1p" || opt == "first-party" || opt == "~3p" || opt == "~third-party" ->
                        firstPartyOnly = true
                    opt.startsWith("domain=") -> {
                        val list = opt.removePrefix("domain=")
                        for (rawDom in list.split('|')) {
                            val d = rawDom.trim()
                            if (d.isEmpty()) continue
                            if (d.startsWith("~")) {
                                val target = d.removePrefix("~")
                                if (target.isNotEmpty()) excludeDomains += target
                            } else {
                                includeDomains += d
                            }
                        }
                    }
                }
            }
            return UBlockOriginRuleOptions(
                includeDomains = includeDomains,
                excludeDomains = excludeDomains,
                thirdPartyOnly = thirdPartyOnly,
                firstPartyOnly = firstPartyOnly,
            )
        }

        private fun domainMatches(host: String, pattern: String): Boolean {
            if (pattern.endsWith(".*")) {
                val prefix = pattern.removeSuffix(".*")
                return host.startsWith("$prefix.") || host.contains(".$prefix.")
            }
            return host == pattern || host.endsWith(".$pattern")
        }

        private fun isSameSite(a: String, b: String): Boolean {
            if (a == b) return true
            return registrableDomain(a) == registrableDomain(b)
        }

        private fun registrableDomain(host: String): String {
            val parts = host.split('.')
            if (parts.size <= 2) return host
            val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
            return if (lastTwo in TWO_LABEL_PUBLIC_SUFFIXES && parts.size >= 3) {
                "${parts[parts.size - 3]}.$lastTwo"
            } else {
                lastTwo
            }
        }
    }
}

sealed class UBlockOriginRule {

    abstract val options: UBlockOriginRuleOptions

    abstract fun matches(url: String, host: String, pageUrl: String = ""): Boolean

    data class DomainRule(
        private val domain: String,
        override val options: UBlockOriginRuleOptions = UBlockOriginRuleOptions.EMPTY,
    ) : UBlockOriginRule() {
        override fun matches(url: String, host: String, pageUrl: String): Boolean =
            (host == domain || host.endsWith(".$domain")) && options.matches(host, pageUrl)
    }

    data class DomainPathRule(
        private val domain: String,
        private val pathRegex: Regex,
        override val options: UBlockOriginRuleOptions = UBlockOriginRuleOptions.EMPTY,
    ) : UBlockOriginRule() {
        override fun matches(url: String, host: String, pageUrl: String): Boolean {
            if (host != domain && !host.endsWith(".$domain")) return false
            if (!options.matches(host, pageUrl)) return false
            val afterScheme = url.substringAfter("://", url)
            val pathStart = afterScheme.indexOf('/')
            val pathAndQuery = if (pathStart >= 0) afterScheme.substring(pathStart) else "/"
            return pathRegex.containsMatchIn(pathAndQuery)
        }
    }

    data class UrlContainsRule(
        private val needle: String,
        override val options: UBlockOriginRuleOptions = UBlockOriginRuleOptions.EMPTY,
    ) : UBlockOriginRule() {
        override fun matches(url: String, host: String, pageUrl: String): Boolean =
            url.contains(needle, ignoreCase = true) && options.matches(host, pageUrl)
    }

    data class PrefixRule(
        private val prefix: String,
        override val options: UBlockOriginRuleOptions = UBlockOriginRuleOptions.EMPTY,
    ) : UBlockOriginRule() {
        override fun matches(url: String, host: String, pageUrl: String): Boolean =
            url.startsWith(prefix, ignoreCase = true) && options.matches(host, pageUrl)
    }

    data class WildcardRule(
        private val regex: Regex,
        override val options: UBlockOriginRuleOptions = UBlockOriginRuleOptions.EMPTY,
    ) : UBlockOriginRule() {
        override fun matches(url: String, host: String, pageUrl: String): Boolean =
            regex.containsMatchIn(url) && options.matches(host, pageUrl)
    }

    companion object {
        fun from(input: String): UBlockOriginRule? {
            val dollarIndex = input.indexOf('$')
            val rule = (if (dollarIndex >= 0) input.substring(0, dollarIndex) else input).trim()
            val optionsRaw = if (dollarIndex >= 0) input.substring(dollarIndex + 1).trim() else null
            if (rule.isBlank()) {
                return null
            }
            // A rule reduced to bare wildcards (e.g. `*` left over from
            // `@@*$ghide,domain=...`) would match every URL.
            if (rule.trimStart('|').all { it == '*' || it == '^' }) {
                return null
            }
            val options = UBlockOriginRuleOptions.parse(optionsRaw) ?: return null

            if (rule.startsWith("||")) {
                val rest = rule.removePrefix("||")
                val domain = rest
                    .takeWhile { it != '^' && it != '/' && it != '*' && it != '?' && it != ':' }
                    .lowercase()
                if (domain.isBlank()) return null
                val tail = rest.substring(domain.length)
                if (tail.isEmpty() || tail == "^") {
                    return DomainRule(domain, options)
                }
                val pathPattern = tail.removePrefix("^")
                if (pathPattern.isEmpty()) {
                    return DomainRule(domain, options)
                }
                val regex = compileWildcardRegex(pathPattern) ?: return null
                return DomainPathRule(domain, regex, options)
            }

            if (rule.startsWith("|http://") || rule.startsWith("|https://")) {
                return PrefixRule(rule.removePrefix("|"), options)
            }

            if (rule.contains('*') || rule.contains('^')) {
                val regex = compileWildcardRegex(rule.removePrefix("|")) ?: return null
                return WildcardRule(regex, options)
            }

            return UrlContainsRule(rule, options)
        }

        private fun compileWildcardRegex(pattern: String): Regex? {
            // uBlock wildcards `*` and `^` must be translated to regex while
            // every other regex metacharacter in the rule (notably `?`, which
            // appears in query strings) is escaped first.
            val starSentinel = "\u0001"
            val caretSentinel = "\u0002"
            val regex = pattern
                .replace("*", starSentinel)
                .replace("^", caretSentinel)
                .replace(Regex("""[\\.+?()\[\]{}|]""")) { "\\" + it.value }
                .replace(starSentinel, ".*")
                .replace(caretSentinel, "[^A-Za-z0-9_%.:-]")
            return try {
                Regex(regex, RegexOption.IGNORE_CASE)
            } catch (exception: Exception) {
                null
            }
        }
    }
}
