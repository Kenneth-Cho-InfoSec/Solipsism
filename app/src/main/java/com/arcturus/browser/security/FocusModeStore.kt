package com.arcturus.browser.security

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores Mindful Focus Mode sessions, per-host blocklists, daily time budgets,
 * and low-stimulation grayscale CSS overrides.
 */
@Singleton
class FocusModeStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()

    fun isFocusActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        preferences.getLong(KEY_FOCUS_END_MS, 0L) > nowMs

    fun startFocusSession(durationMinutes: Int, nowMs: Long = System.currentTimeMillis()) {
        val endMs = nowMs + durationMinutes.coerceAtLeast(1) * 60_000L
        preferences.edit { putLong(KEY_FOCUS_END_MS, endMs) }
    }

    fun stopFocusSession() {
        preferences.edit { putLong(KEY_FOCUS_END_MS, 0L) }
    }

    fun setHostBlockedInFocus(host: String, blocked: Boolean) = synchronized(lock) {
        val set = readStringSet(KEY_BLOCKED_HOSTS).toMutableSet()
        val h = host.lowercase()
        if (blocked) set += h else set -= h
        writeStringSet(KEY_BLOCKED_HOSTS, set)
    }

    fun isHostBlockedInFocus(host: String): Boolean =
        host.lowercase() in readStringSet(KEY_BLOCKED_HOSTS)

    fun setGrayscale(host: String, enabled: Boolean) = synchronized(lock) {
        val set = readStringSet(KEY_GRAYSCALE_HOSTS).toMutableSet()
        val h = host.lowercase()
        if (enabled) set += h else set -= h
        writeStringSet(KEY_GRAYSCALE_HOSTS, set)
    }

    fun isGrayscale(host: String): Boolean =
        host.lowercase() in readStringSet(KEY_GRAYSCALE_HOSTS)

    fun setDailyLimitMinutes(host: String, minutes: Int) = synchronized(lock) {
        val obj = readJsonObject(KEY_DAILY_LIMITS)
        val h = host.lowercase()
        if (minutes <= 0) obj.remove(h) else obj.put(h, minutes)
        preferences.edit { putString(KEY_DAILY_LIMITS, obj.toString()) }
    }

    fun dailyLimitMinutes(host: String): Int =
        readJsonObject(KEY_DAILY_LIMITS).optInt(host.lowercase(), 0)

    fun recordMinutes(host: String, minutes: Int, dayKey: String) = synchronized(lock) {
        val savedDay = preferences.getString(KEY_USAGE_DAY, "")
        val usage = if (savedDay == dayKey) readJsonObject(KEY_DAILY_USAGE) else JSONObject()
        val h = host.lowercase()
        usage.put(h, usage.optInt(h, 0) + minutes.coerceAtLeast(0))
        preferences.edit {
            putString(KEY_USAGE_DAY, dayKey)
            putString(KEY_DAILY_USAGE, usage.toString())
        }
    }

    fun isBlockedNow(host: String, nowMs: Long, dayKey: String): Boolean {
        val h = host.lowercase()
        if (isFocusActive(nowMs) && isHostBlockedInFocus(h)) return true
        val limit = dailyLimitMinutes(h)
        if (limit <= 0) return false
        val savedDay = preferences.getString(KEY_USAGE_DAY, "")
        if (savedDay != dayKey) return false
        return readJsonObject(KEY_DAILY_USAGE).optInt(h, 0) >= limit
    }

    private fun readStringSet(key: String): Set<String> = synchronized(lock) {
        val raw = preferences.getString(key, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        buildSet {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun writeStringSet(key: String, values: Set<String>) {
        val arr = JSONArray().apply { values.forEach(::put) }
        preferences.edit { putString(key, arr.toString()) }
    }

    private fun readJsonObject(key: String): JSONObject =
        runCatching { JSONObject(preferences.getString(key, "{}") ?: "{}") }.getOrElse { JSONObject() }

    companion object {
        private const val KEY_FOCUS_END_MS = "focusEndEpochMs"
        private const val KEY_BLOCKED_HOSTS = "focusBlockedHosts"
        private const val KEY_GRAYSCALE_HOSTS = "focusGrayscaleHosts"
        private const val KEY_DAILY_LIMITS = "focusDailyLimits"
        private const val KEY_DAILY_USAGE = "focusDailyUsage"
        private const val KEY_USAGE_DAY = "focusUsageDay"

        fun buildGrayscaleCssJs(enabled: Boolean): String = if (enabled) {
            "(() => { if (document.documentElement) document.documentElement.style.filter = 'grayscale(100%)'; })();"
        } else {
            "(() => { if (document.documentElement) document.documentElement.style.filter = ''; })();"
        }
    }
}
