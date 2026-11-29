package com.arcturus.browser.browser.proxy

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

data class DomainProxyRule(
    val hostPattern: String,
    val proxyHost: String,
    val proxyPort: Int,
    val scheme: String = "HTTP",
)

/**
 * Stores per-domain split-tunnel proxy rules (e.g., `.onion` or internal hosts).
 */
@Singleton
class PerDomainProxyStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()

    fun all(): List<DomainProxyRule> = synchronized(lock) {
        val raw = preferences.getString(KEY_RULES, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pattern = obj.optString("pattern").takeIf(String::isNotBlank) ?: continue
                val proxyHost = obj.optString("proxyHost").takeIf(String::isNotBlank) ?: continue
                val port = obj.optInt("proxyPort", 0)
                if (port <= 0) continue
                add(DomainProxyRule(pattern, proxyHost, port, obj.optString("scheme", "HTTP")))
            }
        }
    }

    fun upsert(rule: DomainProxyRule) = synchronized(lock) {
        val normalized = rule.copy(hostPattern = rule.hostPattern.trim().lowercase())
        val updated = all().filterNot { it.hostPattern == normalized.hostPattern } + normalized
        persist(updated)
    }

    fun remove(hostPattern: String) = synchronized(lock) {
        val normalized = hostPattern.trim().lowercase()
        persist(all().filterNot { it.hostPattern == normalized })
    }

    fun resolveForUrl(url: String): DomainProxyRule? {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull()?.takeIf(String::isNotBlank)
            ?: return null
        return all().firstOrNull { matchesHost(host, it.hostPattern) }
    }

    private fun matchesHost(host: String, pattern: String): Boolean {
        val p = pattern.lowercase().trim()
        return when {
            p.startsWith("*.") -> {
                val suffix = p.removePrefix("*.")
                host == suffix || host.endsWith(".$suffix")
            }
            p.startsWith(".") -> host.endsWith(p) || host == p.removePrefix(".")
            else -> host == p
        }
    }

    private fun persist(rules: List<DomainProxyRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject()
                    .put("pattern", r.hostPattern)
                    .put("proxyHost", r.proxyHost)
                    .put("proxyPort", r.proxyPort)
                    .put("scheme", r.scheme),
            )
        }
        preferences.edit { putString(KEY_RULES, arr.toString()) }
    }

    private companion object {
        const val KEY_RULES = "perDomainProxyRules"
    }
}
