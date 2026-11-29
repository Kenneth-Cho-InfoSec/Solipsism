package com.arcturus.browser.security

import java.net.IDN
import java.net.URI

data class CleanUrlResult(
    val url: String,
    val strippedCount: Int,
    val strippedParams: List<String>,
)

sealed interface NavigationThreat {
    data class Homograph(val asciiHost: String, val unicodeHost: String) : NavigationThreat
    data class MalwareHost(val host: String) : NavigationThreat
    data class CleartextExecutable(val url: String, val extension: String) : NavigationThreat
}

/**
 * Strips known click/campaign tracking parameters from HTTP(S) URLs and detects
 * navigation security risks (IDN homograph spoofs, cleartext executables, malware hosts).
 */
object PrivacyUrlGuard {

    private val ALWAYS_TRACKING_EXACT = setOf(
        "fbclid",
        "gclid",
        "dclid",
        "gbraid",
        "wbraid",
        "mc_cid",
        "mc_eid",
        "igshid",
        "yclid",
        "msclkid",
        "ref_src",
        "ref_url",
        "spm",
        "_hsenc",
        "_hsmi",
        "vero_id",
        "oly_anon_id",
        "oly_enc_id",
        "wickedid",
        "rb_clickid",
    )

    private val HOST_SCOPED_SI_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "youtu.be",
        "open.spotify.com",
    )

    private val EXECUTABLE_EXTENSIONS = setOf(".apk", ".exe", ".msi", ".sh", ".bat", ".dmg")

    fun stripTrackingParams(rawUrl: String): CleanUrlResult {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return CleanUrlResult(rawUrl, 0, emptyList())
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return CleanUrlResult(rawUrl, 0, emptyList())
        val rawQuery = uri.rawQuery ?: return CleanUrlResult(rawUrl, 0, emptyList())
        if (rawQuery.isEmpty()) return CleanUrlResult(rawUrl, 0, emptyList())

        val host = uri.host?.lowercase().orEmpty()
        val stripped = mutableListOf<String>()
        val kept = mutableListOf<String>()

        for (part in rawQuery.split('&')) {
            val eqIdx = part.indexOf('=')
            val key = (if (eqIdx >= 0) part.substring(0, eqIdx) else part).lowercase()
            if (isTrackingParam(key, host)) {
                stripped += key
            } else {
                kept += part
            }
        }

        if (stripped.isEmpty()) return CleanUrlResult(rawUrl, 0, emptyList())

        val cleaned = buildString {
            append(uri.scheme)
            append("://")
            uri.rawAuthority?.let(::append)
            append(uri.rawPath.orEmpty())
            if (kept.isNotEmpty()) {
                append('?').append(kept.joinToString("&"))
            }
            uri.rawFragment?.let { append('#').append(it) }
        }
        return CleanUrlResult(cleaned, stripped.size, stripped)
    }

    fun inspectNavigation(
        rawUrl: String,
        isMalwareHost: (String) -> Boolean = { false },
    ): NavigationThreat? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null

        if (host.split('.').any { it.startsWith("xn--") }) {
            val unicodeHost = runCatching { IDN.toUnicode(host) }.getOrDefault(host)
            if (hasMixedOrSuspiciousHomographScripts(unicodeHost)) {
                return NavigationThreat.Homograph(asciiHost = host, unicodeHost = unicodeHost)
            }
        }

        if (isMalwareHost(host)) {
            return NavigationThreat.MalwareHost(host)
        }

        if (scheme == "http") {
            val lowerPath = uri.path.orEmpty().lowercase()
            val ext = EXECUTABLE_EXTENSIONS.firstOrNull { lowerPath.endsWith(it) }
            if (ext != null) {
                return NavigationThreat.CleartextExecutable(url = rawUrl, extension = ext)
            }
        }
        return null
    }

    fun upgradeToHttps(rawUrl: String): String? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]" || host.endsWith(".local")) {
            return null
        }
        return "https://" + rawUrl.substringAfter("://")
    }

    fun formatCertificateFingerprint(certBytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(certBytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun isTrackingParam(key: String, host: String): Boolean =
        key.startsWith("utm_") ||
            key in ALWAYS_TRACKING_EXACT ||
            (key == "si" && host in HOST_SCOPED_SI_HOSTS)

    private fun hasMixedOrSuspiciousHomographScripts(unicodeHost: String): Boolean {
        for (label in unicodeHost.split('.')) {
            val scripts = label
                .filter { Character.isLetter(it) }
                .map { Character.UnicodeScript.of(it.code) }
                .filter { it != Character.UnicodeScript.COMMON && it != Character.UnicodeScript.INHERITED }
                .toSet()
            if (scripts.size > 1) return true
            if (scripts.contains(Character.UnicodeScript.CYRILLIC) || scripts.contains(Character.UnicodeScript.GREEK)) {
                return true
            }
        }
        return false
    }
}
