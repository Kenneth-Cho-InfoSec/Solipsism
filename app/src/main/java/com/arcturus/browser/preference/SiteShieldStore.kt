package com.arcturus.browser.preference

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.browser.di.UserPrefs
import com.arcturus.browser.browser.engine.BrowserCore
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class SiteShieldProfile(
    val engineOverride: BrowserCore? = null,
    val blockJavaScript: Boolean? = null,
    val blockThirdPartyCookies: Boolean? = null,
    val allowBackgroundAudio: Boolean? = null,
    val allowCleartextHttp: Boolean? = null,
    val pinnedCertSha256: String? = null,
) {
    val isEmpty: Boolean
        get() = engineOverride == null &&
            blockJavaScript == null &&
            blockThirdPartyCookies == null &&
            allowBackgroundAudio == null &&
            allowCleartextHttp == null &&
            pinnedCertSha256 == null
}

/**
 * Stores per-origin engine routing and WebView privacy shield overrides.
 */
@Singleton
class SiteShieldStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()
    @Volatile private var cachedRoot: JSONObject? = null

    fun profileFor(url: String): SiteShieldProfile {
        val origin = SitePermissionStore.normalizeOrigin(url) ?: return SiteShieldProfile()
        val obj = synchronized(lock) { read().optJSONObject(origin) } ?: return SiteShieldProfile()
        val engine = obj.optString(KEY_ENGINE).takeIf(String::isNotBlank)?.let {
            runCatching { BrowserCore.valueOf(it) }.getOrNull()
        }
        return SiteShieldProfile(
            engineOverride = engine,
            blockJavaScript = obj.optNullableBoolean(KEY_BLOCK_JS),
            blockThirdPartyCookies = obj.optNullableBoolean(KEY_BLOCK_3P_COOKIES),
            allowBackgroundAudio = obj.optNullableBoolean(KEY_ALLOW_BG_AUDIO),
            allowCleartextHttp = obj.optNullableBoolean(KEY_ALLOW_HTTP),
            pinnedCertSha256 = obj.optString(KEY_PINNED_CERT).takeIf(String::isNotBlank),
        )
    }

    fun engineFor(url: String, defaultCore: BrowserCore): BrowserCore =
        profileFor(url).engineOverride ?: defaultCore

    fun setEngineOverride(url: String, core: BrowserCore?) = updateOrigin(url) {
        if (core == null) remove(KEY_ENGINE) else put(KEY_ENGINE, core.name)
    }

    fun setBlockJavaScript(url: String, block: Boolean?) = updateOrigin(url) {
        putNullableBoolean(KEY_BLOCK_JS, block)
    }

    fun setBlockThirdPartyCookies(url: String, block: Boolean?) = updateOrigin(url) {
        putNullableBoolean(KEY_BLOCK_3P_COOKIES, block)
    }

    fun setAllowBackgroundAudio(url: String, allow: Boolean?) = updateOrigin(url) {
        putNullableBoolean(KEY_ALLOW_BG_AUDIO, allow)
    }

    fun setAllowCleartextHttp(url: String, allow: Boolean?) = updateOrigin(url) {
        putNullableBoolean(KEY_ALLOW_HTTP, allow)
    }

    fun setPinnedCertSha256(url: String, fingerprint: String?) = updateOrigin(url) {
        if (fingerprint.isNullOrBlank()) remove(KEY_PINNED_CERT) else put(KEY_PINNED_CERT, fingerprint)
    }

    fun exportRawJson(): String = synchronized(lock) {
        read().toString()
    }

    fun importRawJson(raw: String, merge: Boolean) {
        val incoming = runCatching { JSONObject(raw) }.getOrNull() ?: return
        synchronized(lock) {
            val target = if (merge) JSONObject(read().toString()) else JSONObject()
            incoming.keys().forEach { key ->
                val obj = incoming.optJSONObject(key) ?: return@forEach
                target.put(key, obj)
            }
            persist(target)
        }
    }

    fun clearOrigin(url: String) {
        val origin = SitePermissionStore.normalizeOrigin(url) ?: return
        synchronized(lock) {
            val root = read()
            root.remove(origin)
            persist(root)
        }
    }

    fun savedOrigins(): List<String> = synchronized(lock) {
        read().keys().asSequence().filter { SitePermissionStore.normalizeOrigin(it) != null }.sorted().toList()
    }

    private inline fun updateOrigin(url: String, mutate: JSONObject.() -> Unit) {
        val origin = SitePermissionStore.normalizeOrigin(url) ?: return
        synchronized(lock) {
            val root = read()
            val site = root.optJSONObject(origin) ?: JSONObject()
            site.mutate()
            if (site.length() == 0) root.remove(origin) else root.put(origin, site)
            persist(root)
        }
    }

    private fun read(): JSONObject = cachedRoot ?: runCatching {
        JSONObject(preferences.getString(STORAGE_KEY, "{}") ?: "{}")
    }.getOrElse { JSONObject() }.also { cachedRoot = it }

    private fun persist(root: JSONObject) {
        cachedRoot = root
        preferences.edit { putString(STORAGE_KEY, root.toString()) }
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? =
        if (has(key)) optBoolean(key) else null

    private fun JSONObject.putNullableBoolean(key: String, value: Boolean?) {
        if (value == null) remove(key) else put(key, value)
    }

    private companion object {
        const val STORAGE_KEY = "siteShieldProfiles"
        const val KEY_ENGINE = "engine"
        const val KEY_BLOCK_JS = "blockJs"
        const val KEY_BLOCK_3P_COOKIES = "block3pCookies"
        const val KEY_ALLOW_BG_AUDIO = "allowBgAudio"
        const val KEY_ALLOW_HTTP = "allowHttp"
        const val KEY_PINNED_CERT = "pinnedCertSha256"
    }
}
