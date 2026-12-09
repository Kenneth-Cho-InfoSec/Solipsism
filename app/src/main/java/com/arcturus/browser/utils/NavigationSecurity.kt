package com.arcturus.browser.utils

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import android.webkit.URLUtil
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * Centralized top-level navigation checks. Subresource loading remains WebView's job; these checks
 * gate URLs supplied by external intents, the address bar, and browser-level redirects.
 */
object NavigationSecurity {

    const val GENERATED_HTML_DIR = "generated-html"
    const val HOMEPAGE_DIR = "homepage"

    private val blockedTopLevelSchemes = setOf("javascript", "data", "inline")
    private const val MAX_URL_LENGTH = 8192

    /** App-private roots whose generated pages may be loaded as file:// URLs. */
    fun trustedInternalRoots(context: Context): List<File> = listOf(
        File(context.filesDir, GENERATED_HTML_DIR),
        File(context.filesDir, HOMEPAGE_DIR),
    )

    /** Host for display, or the raw URL when it has none (about:blank, file paths). */
    fun hostLabel(url: String): String =
        runCatching { url.toUri().host }.getOrNull()?.takeIf(String::isNotBlank) ?: url

    fun sanitizeUserInput(input: String): String {
        return input
            .filterNot { it.code in 0..31 || it.code == 127 }
            .trim()
            .take(MAX_URL_LENGTH)
    }

    /** Strict http(s) destination: no control chars, real host. For intent:// targets and ACTION_VIEW hand-offs. */
    fun isSafeHttpDestination(url: String): Boolean {
        if (url.isBlank() || url.any(Char::isISOControl)) return false
        if (!isAllowedFromExternalIntent(url)) return false
        return runCatching { URI(url).host }.getOrNull()?.isNotBlank() == true
    }

    fun isAllowedFromExternalIntent(url: String): Boolean {
        val sanitized = sanitizeUserInput(url)
        return URLUtil.isNetworkUrl(sanitized)
    }

    fun isAllowedTopLevelNavigation(
        url: String,
        trustedInternalRoots: Collection<File> = emptyList()
    ): Boolean {
        val sanitized = sanitizeUserInput(url)
        val scheme = sanitized.toUri().scheme?.lowercase(Locale.ROOT)

        if (scheme in blockedTopLevelSchemes) {
            return false
        }

        return URLUtil.isNetworkUrl(sanitized)
            || URLUtil.isAboutUrl(sanitized)
            || isTrustedInternalFileUrl(sanitized, trustedInternalRoots)
    }

    /**
     * Allows only app-private generated pages. A filename such as homepage.html is not enough:
     * public storage can be replaced by another app and must never become executable browser
     * content.
     */
    fun isTrustedInternalFileUrl(url: String, trustedInternalRoots: Collection<File>): Boolean {
        if (trustedInternalRoots.isEmpty() || !URLUtil.isFileUrl(url)) return false
        val path = runCatching { url.toUri().path }.getOrNull() ?: return false
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        return trustedInternalRoots.any { rootCandidate ->
            val root = runCatching { rootCandidate.canonicalFile }.getOrNull() ?: return@any false
            target == root || target.path.startsWith(root.path + File.separator)
        }
    }
}
