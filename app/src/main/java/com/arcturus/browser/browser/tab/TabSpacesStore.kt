package com.arcturus.browser.browser.tab

import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcturus.browser.AccentPalette
import com.arcturus.browser.browser.di.UserPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class TabSpace(
    val id: String,
    val name: String,
    val accent: AccentPalette? = null,
    val isVault: Boolean = false,
    val icon: String = "",
)

/**
 * Persists isolated tab Spaces and in-session tab-to-space assignments on the Arcturus rail.
 */
@Singleton
class TabSpacesStore @Inject constructor(
    @UserPrefs private val preferences: SharedPreferences,
) {
    private val lock = Any()
    private val tabAssignments = ConcurrentHashMap<Int, String>()
    @Volatile private var cachedSpaces: List<TabSpace>? = null
    @Volatile private var activeSpaceIdCache: String =
        preferences.getString(KEY_ACTIVE_SPACE, DEFAULT_SPACE_ID) ?: DEFAULT_SPACE_ID

    fun spaces(): List<TabSpace> = synchronized(lock) { readSpaces() }

    fun activeSpaceId(): String = activeSpaceIdCache

    fun activeSpace(): TabSpace =
        spaces().find { it.id == activeSpaceIdCache } ?: defaultSpace()

    fun setActiveSpace(spaceId: String): TabSpace = synchronized(lock) {
        val resolved = readSpaces().find { it.id == spaceId } ?: defaultSpace()
        activeSpaceIdCache = resolved.id
        preferences.edit { putString(KEY_ACTIVE_SPACE, resolved.id) }
        resolved
    }

    fun createSpace(
        name: String,
        accent: AccentPalette? = null,
        isVault: Boolean = false,
        icon: String = "",
    ): TabSpace = synchronized(lock) {
        val cleanName = name.trim().ifBlank { "Space" }
        val created = TabSpace(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            accent = accent,
            isVault = isVault,
            icon = icon.trim(),
        )
        val current = readSpaces().toMutableList().apply { add(created) }
        persistSpaces(current)
        created
    }

    fun updateSpaceStyle(
        spaceId: String,
        accent: AccentPalette?,
        icon: String,
    ): Boolean = synchronized(lock) {
        val current = readSpaces()
        if (current.none { it.id == spaceId }) return false
        persistSpaces(
            current.map {
                if (it.id == spaceId) it.copy(accent = accent, icon = icon.trim()) else it
            },
        )
        true
    }

    fun renameSpace(spaceId: String, newName: String): Boolean = synchronized(lock) {
        if (spaceId == DEFAULT_SPACE_ID) return false
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val current = readSpaces()
        if (current.none { it.id == spaceId }) return false
        persistSpaces(current.map { if (it.id == spaceId) it.copy(name = trimmed) else it })
        true
    }

    fun deleteSpace(spaceId: String): Boolean = synchronized(lock) {
        if (spaceId == DEFAULT_SPACE_ID) return false
        val current = readSpaces()
        if (current.none { it.id == spaceId }) return false
        persistSpaces(current.filterNot { it.id == spaceId })
        tabAssignments.entries.filter { it.value == spaceId }.forEach { (tabId, _) ->
            tabAssignments[tabId] = DEFAULT_SPACE_ID
        }
        if (activeSpaceIdCache == spaceId) {
            activeSpaceIdCache = DEFAULT_SPACE_ID
            preferences.edit { putString(KEY_ACTIVE_SPACE, DEFAULT_SPACE_ID) }
        }
        true
    }

    fun spaceForTab(tabId: Int): String = tabAssignments[tabId] ?: DEFAULT_SPACE_ID

    fun assignTab(tabId: Int, spaceId: String = activeSpaceIdCache) {
        val target = if (spaces().any { it.id == spaceId }) spaceId else DEFAULT_SPACE_ID
        tabAssignments[tabId] = target
    }

    fun removeTab(tabId: Int) {
        tabAssignments.remove(tabId)
    }

    fun exportRawJson(): String = synchronized(lock) {
        preferences.getString(KEY_SPACES, "[]") ?: "[]"
    }

    fun importRawJson(raw: String, merge: Boolean) {
        val incoming = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf(String::isNotBlank) ?: continue
                    val name = obj.optString("name").takeIf(String::isNotBlank) ?: continue
                    val accent = obj.optString("accent").takeIf(String::isNotBlank)?.let {
                        runCatching { AccentPalette.valueOf(it) }.getOrNull()
                    }
                    add(
                        TabSpace(
                            id = id,
                            name = name,
                            accent = accent,
                            isVault = obj.optBoolean("vault", false),
                            icon = obj.optString("icon", ""),
                        ),
                    )
                }
            }
        }.getOrNull() ?: return
        synchronized(lock) {
            val merged = if (merge) {
                val existing = readSpaces().toMutableList()
                val existingIds = existing.mapTo(mutableSetOf()) { it.id }
                incoming.filter { it.id !in existingIds }.forEach(existing::add)
                existing
            } else {
                val list = incoming.toMutableList()
                if (list.none { it.id == DEFAULT_SPACE_ID }) list.add(0, defaultSpace())
                list
            }
            persistSpaces(merged)
        }
    }

    fun tabsInSpace(tabs: List<TabModel>, spaceId: String = activeSpaceIdCache): List<TabModel> {
        val validIds = spaces().mapTo(mutableSetOf()) { it.id }
        val normalized = if (spaceId in validIds) spaceId else DEFAULT_SPACE_ID
        return tabs.filter { tab ->
            val assigned = tabAssignments[tab.id] ?: DEFAULT_SPACE_ID
            val resolved = if (assigned in validIds) assigned else DEFAULT_SPACE_ID
            resolved == normalized
        }
    }

    private fun defaultSpace() = TabSpace(id = DEFAULT_SPACE_ID, name = DEFAULT_SPACE_NAME)

    private fun readSpaces(): List<TabSpace> {
        cachedSpaces?.let { return it }
        val parsed = runCatching {
            val raw = preferences.getString(KEY_SPACES, null) ?: return@runCatching listOf(defaultSpace())
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    if (id.isBlank() || name.isBlank()) continue
                    val accent = obj.optString("accent").takeIf(String::isNotBlank)?.let {
                        runCatching { AccentPalette.valueOf(it) }.getOrNull()
                    }
                    add(
                        TabSpace(
                            id = id,
                            name = name,
                            accent = accent,
                            isVault = obj.optBoolean("vault"),
                            icon = obj.optString("icon", ""),
                        ),
                    )
                }
            }
        }.getOrElse { emptyList() }
        val withDefault = if (parsed.any { it.id == DEFAULT_SPACE_ID }) parsed else listOf(defaultSpace()) + parsed
        cachedSpaces = withDefault
        return withDefault
    }

    private fun persistSpaces(spaces: List<TabSpace>) {
        cachedSpaces = spaces
        val arr = JSONArray()
        spaces.forEach { sp ->
            arr.put(
                JSONObject()
                    .put("id", sp.id)
                    .put("name", sp.name)
                    .put("accent", sp.accent?.name ?: "")
                    .put("vault", sp.isVault)
                    .put("icon", sp.icon),
            )
        }
        preferences.edit { putString(KEY_SPACES, arr.toString()) }
    }

    companion object {
        const val DEFAULT_SPACE_ID = "default"
        private const val DEFAULT_SPACE_NAME = "Main"
        private const val KEY_SPACES = "tabSpacesList"
        private const val KEY_ACTIVE_SPACE = "tabActiveSpaceId"
    }
}
